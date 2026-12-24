package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;

/**
 * Downcalls into libzstd's stable C API, and the constants we need from it.
 *
 * The library is the one the system provides, not one we ship. It stays loaded for the JVM's lifetime.
 */
final class ZstdLibrary {

    /** size_t: the FFM API runs hakunapi only on 64-bit platforms */
    static final ValueLayout.OfLong C_SIZE = ValueLayout.JAVA_LONG;
    static final ValueLayout.OfInt C_INT = ValueLayout.JAVA_INT;
    static final ValueLayout C_PTR = ValueLayout.ADDRESS;

    /** ZSTD_inBuffer and ZSTD_outBuffer: { void* ptr; size_t size; size_t pos; } */
    static final MemoryLayout BUFFER = MemoryLayout.structLayout(C_PTR, C_SIZE, C_SIZE);

    /** ZSTD_cParameter */
    static final int C_COMPRESSION_LEVEL = 100;
    static final int C_WINDOW_LOG = 101;

    /** ZSTD_EndDirective */
    static final int E_CONTINUE = 0;
    static final int E_FLUSH = 1;
    static final int E_END = 2;

    /** ZSTD_ResetDirective */
    static final int RESET_SESSION_ONLY = 1;

    // ZSTD_compressStream2 is stable since this
    private static final int MIN_VERSION = 10400;

    final int version;
    final MethodHandle createCCtx;
    final MethodHandle freeCCtx;
    final MethodHandle setParameter;
    final MethodHandle reset;
    final MethodHandle compressStream2;
    final MethodHandle sizeofCCtx;
    private final MethodHandle isError;
    private final MethodHandle getErrorName;

    /**
     * @param library a path to the library file, or null for the platform's library name on the
     *                dynamic linker's search path
     * @throws IllegalArgumentException when the library cannot be loaded or is too old
     */
    ZstdLibrary(String library) throws IllegalArgumentException {
        SymbolLookup lookup = lookup(library);
        // Checked before binding the rest, so a too old library fails with its version
        version = getVersion(fn(lookup, "ZSTD_versionNumber", C_INT));
        if (version < MIN_VERSION) {
            throw new IllegalArgumentException("libzstd " + version() + " is too old, 1.4.0 or newer is needed");
        }
        createCCtx = fn(lookup, "ZSTD_createCCtx", C_PTR);
        freeCCtx = fn(lookup, "ZSTD_freeCCtx", C_SIZE, C_PTR);
        setParameter = fn(lookup, "ZSTD_CCtx_setParameter", C_SIZE, C_PTR, C_INT, C_INT);
        reset = fn(lookup, "ZSTD_CCtx_reset", C_SIZE, C_PTR, C_INT);
        compressStream2 = fn(lookup, "ZSTD_compressStream2", C_SIZE, C_PTR, C_PTR, C_PTR, C_INT);
        sizeofCCtx = fn(lookup, "ZSTD_sizeof_CCtx", C_SIZE, C_PTR);
        isError = fn(lookup, "ZSTD_isError", C_INT, C_SIZE);
        getErrorName = fn(lookup, "ZSTD_getErrorName", C_PTR, C_SIZE);
    }

    String version() {
        return version / 10000 + "." + version / 100 % 100 + "." + version % 100;
    }

    /** @return the code, when it is not an error */
    long check(long code) throws IOException {
        try {
            if ((int) isError.invokeExact(code) == 0) {
                return code;
            }
            MemorySegment name = (MemorySegment) getErrorName.invokeExact(code);
            throw new IOException("zstd: " + name.reinterpret(Long.MAX_VALUE).getString(0));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** For the catch around invokeExact, which declares Throwable */
    static IOException rethrow(Throwable t) {
        if (t instanceof IOException e) {
            return e;
        }
        if (t instanceof RuntimeException e) {
            throw e;
        }
        if (t instanceof Error e) {
            throw e;
        }
        throw new IllegalStateException(t);
    }

    private static SymbolLookup lookup(String library) {
        // The arena is global on purpose: the library stays loaded for the JVM
        Arena arena = Arena.global();
        if (library != null) {
            try {
                return SymbolLookup.libraryLookup(Path.of(library), arena);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("could not load " + library, e);
            }
        }
        // libzstd.so without a version is in the development packages only
        String name = System.mapLibraryName("zstd");
        String versioned = name.endsWith(".so") ? name + ".1" : name.replace(".dylib", ".1.dylib");
        try {
            return SymbolLookup.libraryLookup(versioned, arena);
        } catch (IllegalArgumentException e) {
            try {
                return SymbolLookup.libraryLookup(name, arena);
            } catch (IllegalArgumentException e2) {
                throw new IllegalArgumentException("could not load " + versioned + " or " + name, e2);
            }
        }
    }

    private static MethodHandle fn(SymbolLookup lookup, String name, MemoryLayout result, MemoryLayout... args) {
        MemorySegment symbol = lookup.find(name)
                .orElseThrow(() -> new IllegalArgumentException("libzstd has no " + name));
        return Linker.nativeLinker().downcallHandle(symbol, FunctionDescriptor.of(result, args));
    }

    private static int getVersion(MethodHandle versionNumber) {
        try {
            return (int) versionNumber.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

}
