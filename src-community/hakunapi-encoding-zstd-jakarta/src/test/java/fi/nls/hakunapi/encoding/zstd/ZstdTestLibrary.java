package fi.nls.hakunapi.encoding.zstd;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

import org.junit.Assume;

/**
 * The libzstd for tests, from the dynamic linker's search path. Without one the tests skip, so a JDK 22+ build
 * does not need it installed - unless ZSTD_REQUIRED is set, as CI does.
 */
public class ZstdTestLibrary {

    private ZstdTestLibrary() {
        // Block init
    }

    public static Zstd loadOrSkip(ZstdSettings settings) {
        Zstd zstd = Zstd.load(settings);
        if (zstd == null && System.getenv("ZSTD_REQUIRED") != null) {
            throw new IllegalStateException("libzstd is not installed");
        }
        Assume.assumeNotNull(zstd);
        return zstd;
    }

    /**
     * Decodes all of the frames in b
     *
     * @throws IOException when the last frame has no end or something is not zstd
     */
    public static byte[] decode(byte[] b) throws IOException {
        Decoded d = decodeSoFar(b);
        if (!d.whole) {
            throw new IOException("truncated");
        }
        return d.bytes;
    }

    public record Decoded(byte[] bytes, boolean whole) {
    }

    /** Decodes what can be, as a browser does to a response that is still coming */
    public static Decoded decodeSoFar(byte[] b) throws IOException {
        String name = System.mapLibraryName("zstd") + (System.mapLibraryName("zstd").endsWith(".so") ? ".1" : "");
        try (Arena arena = Arena.ofConfined()) {
            SymbolLookup lookup = SymbolLookup.libraryLookup(name, Arena.global());
            MethodHandle create = fn(lookup, "ZSTD_createDCtx", FunctionDescriptor.of(ValueLayout.ADDRESS));
            MethodHandle free = fn(lookup, "ZSTD_freeDCtx", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
            MethodHandle decompress = fn(lookup, "ZSTD_decompressStream", FunctionDescriptor.of(ValueLayout.JAVA_LONG,
                    ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            MethodHandle isError = fn(lookup, "ZSTD_isError", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG));
            MemorySegment in = arena.allocate(Math.max(1, b.length));
            MemorySegment.copy(b, 0, in, ValueLayout.JAVA_BYTE, 0, b.length);
            MemorySegment out = arena.allocate(1 << 16);
            MemorySegment inBuffer = arena.allocate(ZstdLibrary.BUFFER);
            MemorySegment outBuffer = arena.allocate(ZstdLibrary.BUFFER);
            inBuffer.set(ValueLayout.ADDRESS, 0, in);
            inBuffer.set(ValueLayout.JAVA_LONG, 8, b.length);
            outBuffer.set(ValueLayout.ADDRESS, 0, out);
            outBuffer.set(ValueLayout.JAVA_LONG, 8, 1 << 16);
            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
            MemorySegment ctx = (MemorySegment) create.invokeExact();
            long left;
            int n;
            do {
                outBuffer.set(ValueLayout.JAVA_LONG, 16, 0);
                left = (long) decompress.invokeExact(ctx, outBuffer, inBuffer);
                if ((int) isError.invokeExact(left) != 0) {
                    throw new IOException("not zstd");
                }
                n = (int) outBuffer.get(ValueLayout.JAVA_LONG, 16);
                decoded.write(out.asSlice(0, n).toArray(ValueLayout.JAVA_BYTE), 0, n);
            } while (inBuffer.get(ValueLayout.JAVA_LONG, 16) < b.length || left != 0 && n == 1 << 16);
            long ignored = (long) free.invokeExact(ctx);
            return new Decoded(decoded.toByteArray(), left == 0);
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static MethodHandle fn(SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(lookup.find(name).orElseThrow(), descriptor);
    }

}
