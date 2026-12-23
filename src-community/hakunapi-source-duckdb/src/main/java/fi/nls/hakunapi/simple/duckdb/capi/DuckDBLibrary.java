package fi.nls.hakunapi.simple.duckdb.capi;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.sql.SQLException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Downcalls into libduckdb's C API, and the constants we need from it.
 *
 * The library is the one the system provides, not one we ship: {@code duckdb.library} names the
 * file, otherwise the platform name ({@code libduckdb.so}, ...) is looked up on the dynamic
 * linker's search path. The library stays loaded for the JVM's lifetime; loading the same one again
 * gets the same library, only the handles are bound anew.
 */
public class DuckDBLibrary {

    private static final Logger LOG = LoggerFactory.getLogger(DuckDBLibrary.class);

    public static final ValueLayout.OfInt C_INT = ValueLayout.JAVA_INT;
    public static final ValueLayout.OfLong C_IDX = ValueLayout.JAVA_LONG;
    public static final ValueLayout.OfBoolean C_BOOL = ValueLayout.JAVA_BOOLEAN;
    public static final ValueLayout.OfByte C_UINT8 = ValueLayout.JAVA_BYTE;
    public static final AddressLayout C_PTR = ValueLayout.ADDRESS;

    /**
     * duckdb_result, passed by value to duckdb_fetch_chunk: five deprecated fields and
     * internal_data. Its size is part of the stable C API.
     */
    public static final StructLayout RESULT = MemoryLayout.structLayout(
            C_IDX, C_IDX, C_IDX, C_PTR, C_PTR, C_PTR);
    /** duckdb_date { int32_t days; } */
    public static final StructLayout DATE = MemoryLayout.structLayout(ValueLayout.JAVA_INT);
    /** duckdb_timestamp { int64_t micros; }, also duckdb_timestamp_tz */
    public static final StructLayout TIMESTAMP = MemoryLayout.structLayout(ValueLayout.JAVA_LONG);

    /** allowed_directories and allowed_paths, which the source confines DuckDB with */
    public static final int MIN_MAJOR = 1;
    public static final int MIN_MINOR = 2;

    public static final int DUCKDB_SUCCESS = 0;

    // duckdb_type
    public static final int TYPE_BOOLEAN = 1;
    public static final int TYPE_TINYINT = 2;
    public static final int TYPE_SMALLINT = 3;
    public static final int TYPE_INTEGER = 4;
    public static final int TYPE_BIGINT = 5;
    public static final int TYPE_UTINYINT = 6;
    public static final int TYPE_USMALLINT = 7;
    public static final int TYPE_UINTEGER = 8;
    public static final int TYPE_UBIGINT = 9;
    public static final int TYPE_FLOAT = 10;
    public static final int TYPE_DOUBLE = 11;
    public static final int TYPE_TIMESTAMP = 12;
    public static final int TYPE_DATE = 13;
    public static final int TYPE_HUGEINT = 16;
    public static final int TYPE_VARCHAR = 17;
    public static final int TYPE_BLOB = 18;
    public static final int TYPE_DECIMAL = 19;
    public static final int TYPE_TIMESTAMP_S = 20;
    public static final int TYPE_TIMESTAMP_MS = 21;
    public static final int TYPE_TIMESTAMP_NS = 22;
    public static final int TYPE_UUID = 27;
    public static final int TYPE_TIMESTAMP_TZ = 31;
    public static final int TYPE_GEOMETRY = 40;

    /** Size of duckdb_string_t, the element of a VARCHAR / BLOB vector */
    public static final int STRING_T_SIZE = 16;
    /** A duckdb_string_t of at most this many bytes stores them inline, after the length */
    public static final int STRING_T_INLINE_LENGTH = 12;

    private static final Linker LINKER = Linker.nativeLinker();

    public final String version;

    public final MethodHandle library_version;
    public final MethodHandle free;

    public final MethodHandle create_config;
    public final MethodHandle set_config;
    public final MethodHandle destroy_config;
    public final MethodHandle open_ext;
    public final MethodHandle close;
    public final MethodHandle connect;
    public final MethodHandle disconnect;
    public final MethodHandle interrupt;

    public final MethodHandle query;
    public final MethodHandle destroy_result;
    public final MethodHandle result_error;
    public final MethodHandle result_is_streaming;
    public final MethodHandle column_count;
    public final MethodHandle column_name;
    public final MethodHandle column_logical_type;

    public final MethodHandle get_type_id;
    public final MethodHandle logical_type_get_alias;
    public final MethodHandle decimal_scale;
    public final MethodHandle decimal_internal_type;
    public final MethodHandle destroy_logical_type;

    public final MethodHandle prepare;
    public final MethodHandle prepare_error;
    public final MethodHandle destroy_prepare;
    public final MethodHandle bind_boolean;
    public final MethodHandle bind_int32;
    public final MethodHandle bind_int64;
    public final MethodHandle bind_float;
    public final MethodHandle bind_double;
    public final MethodHandle bind_varchar_length;
    public final MethodHandle bind_blob;
    public final MethodHandle bind_date;
    public final MethodHandle bind_timestamp;
    public final MethodHandle bind_timestamp_tz;
    public final MethodHandle bind_null;
    public final MethodHandle execute_prepared;
    public final MethodHandle execute_prepared_streaming;

    public final MethodHandle fetch_chunk;
    public final MethodHandle data_chunk_get_size;
    public final MethodHandle data_chunk_get_vector;
    public final MethodHandle vector_get_data;
    public final MethodHandle vector_get_validity;
    public final MethodHandle destroy_data_chunk;

    private static SymbolLookup lookup(String library) {
        // The arena is global on purpose: the library stays loaded for the JVM
        Arena arena = Arena.global();
        if (library != null) {
            try {
                return SymbolLookup.libraryLookup(Path.of(library), arena);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Could not load DuckDB library " + library, e);
            }
        }
        String name = System.mapLibraryName("duckdb");
        try {
            return SymbolLookup.libraryLookup(name, arena);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Could not load " + name
                    + ". Install libduckdb, or point duckdb.library at the library file", e);
        }
    }

    /**
     * @param library a path to the library file, or null for the platform's library name on the
     *                dynamic linker's search path
     * @throws IllegalArgumentException when the library cannot be loaded or is too old
     */
    public DuckDBLibrary(String library) throws IllegalArgumentException {
        SymbolLookup lookup = lookup(library);
        library_version = fn(lookup, "duckdb_library_version", C_PTR);
        free = fnVoid(lookup, "duckdb_free", C_PTR);

        // Checked before binding the rest, so a too old library fails with its version
        // rather than with whichever symbol it happens to lack
        version = getVersion(library_version);
        checkVersion(version);

        create_config = fn(lookup, "duckdb_create_config", C_INT, C_PTR);
        set_config = fn(lookup, "duckdb_set_config", C_INT, C_PTR, C_PTR, C_PTR);
        destroy_config = fnVoid(lookup, "duckdb_destroy_config", C_PTR);
        open_ext = fn(lookup, "duckdb_open_ext", C_INT, C_PTR, C_PTR, C_PTR, C_PTR);
        close = fnVoid(lookup, "duckdb_close", C_PTR);
        connect = fn(lookup, "duckdb_connect", C_INT, C_PTR, C_PTR);
        disconnect = fnVoid(lookup, "duckdb_disconnect", C_PTR);
        interrupt = fnVoid(lookup, "duckdb_interrupt", C_PTR);

        query = fn(lookup, "duckdb_query", C_INT, C_PTR, C_PTR, C_PTR);
        destroy_result = fnVoid(lookup, "duckdb_destroy_result", C_PTR);
        result_error = fn(lookup, "duckdb_result_error", C_PTR, C_PTR);
        result_is_streaming = fn(lookup, "duckdb_result_is_streaming", C_BOOL, RESULT);
        column_count = fn(lookup, "duckdb_column_count", C_IDX, C_PTR);
        column_name = fn(lookup, "duckdb_column_name", C_PTR, C_PTR, C_IDX);
        column_logical_type = fn(lookup, "duckdb_column_logical_type", C_PTR, C_PTR, C_IDX);

        get_type_id = fn(lookup, "duckdb_get_type_id", C_INT, C_PTR);
        logical_type_get_alias = fn(lookup, "duckdb_logical_type_get_alias", C_PTR, C_PTR);
        decimal_scale = fn(lookup, "duckdb_decimal_scale", C_UINT8, C_PTR);
        decimal_internal_type = fn(lookup, "duckdb_decimal_internal_type", C_INT, C_PTR);
        destroy_logical_type = fnVoid(lookup, "duckdb_destroy_logical_type", C_PTR);

        prepare = fn(lookup, "duckdb_prepare", C_INT, C_PTR, C_PTR, C_PTR);
        prepare_error = fn(lookup, "duckdb_prepare_error", C_PTR, C_PTR);
        destroy_prepare = fnVoid(lookup, "duckdb_destroy_prepare", C_PTR);
        bind_boolean = fn(lookup, "duckdb_bind_boolean", C_INT, C_PTR, C_IDX, C_BOOL);
        bind_int32 = fn(lookup, "duckdb_bind_int32", C_INT, C_PTR, C_IDX, ValueLayout.JAVA_INT);
        bind_int64 = fn(lookup, "duckdb_bind_int64", C_INT, C_PTR, C_IDX, ValueLayout.JAVA_LONG);
        bind_float = fn(lookup, "duckdb_bind_float", C_INT, C_PTR, C_IDX, ValueLayout.JAVA_FLOAT);
        bind_double = fn(lookup, "duckdb_bind_double", C_INT, C_PTR, C_IDX, ValueLayout.JAVA_DOUBLE);
        bind_varchar_length = fn(lookup, "duckdb_bind_varchar_length", C_INT, C_PTR, C_IDX, C_PTR, C_IDX);
        bind_blob = fn(lookup, "duckdb_bind_blob", C_INT, C_PTR, C_IDX, C_PTR, C_IDX);
        bind_date = fn(lookup, "duckdb_bind_date", C_INT, C_PTR, C_IDX, DATE);
        bind_timestamp = fn(lookup, "duckdb_bind_timestamp", C_INT, C_PTR, C_IDX, TIMESTAMP);
        bind_timestamp_tz = fn(lookup, "duckdb_bind_timestamp_tz", C_INT, C_PTR, C_IDX, TIMESTAMP);
        bind_null = fn(lookup, "duckdb_bind_null", C_INT, C_PTR, C_IDX);
        execute_prepared = fn(lookup, "duckdb_execute_prepared", C_INT, C_PTR, C_PTR);
        // Deprecated since 1.1, but the only way to a result that is not materialised before
        // the first chunk. duckdb_pending_prepared_streaming is deprecated alike.
        execute_prepared_streaming = fn(lookup, "duckdb_execute_prepared_streaming", C_INT, C_PTR, C_PTR);

        fetch_chunk = fn(lookup, "duckdb_fetch_chunk", C_PTR, RESULT);
        data_chunk_get_size = fn(lookup, "duckdb_data_chunk_get_size", C_IDX, C_PTR);
        data_chunk_get_vector = fn(lookup, "duckdb_data_chunk_get_vector", C_PTR, C_PTR, C_IDX);
        vector_get_data = fn(lookup, "duckdb_vector_get_data", C_PTR, C_PTR);
        vector_get_validity = fn(lookup, "duckdb_vector_get_validity", C_PTR, C_PTR);
        destroy_data_chunk = fnVoid(lookup, "duckdb_destroy_data_chunk", C_PTR);

        LOG.info("Loaded DuckDB {}", version);
    }

    /** A C string owned by DuckDB, or null for NULL */
    public static String getString(MemorySegment cstr) {
        if (cstr.equals(MemorySegment.NULL)) {
            return null;
        }
        return cstr.reinterpret(Long.MAX_VALUE).getString(0);
    }

    /** Reads, then frees, a C string DuckDB allocated for the caller */
    public String getStringAndFree(MemorySegment cstr) {
        if (cstr.equals(MemorySegment.NULL)) {
            return null;
        }
        try {
            return getString(cstr);
        } finally {
            try {
                free.invokeExact(cstr);
            } catch (Throwable t) {
                throw new RuntimeException(t);
            }
        }
    }

    /**
     * For the catch around invokeExact, which declares Throwable: SQLExceptions (ours) and
     * unchecked ones pass as they are, anything else is wrapped.
     */
    public static SQLException toSQLException(Throwable t) {
        if (t instanceof SQLException e) {
            return e;
        }
        if (t instanceof RuntimeException e) {
            throw e;
        }
        if (t instanceof Error e) {
            throw e;
        }
        return new SQLException(t);
    }

    private static String getVersion(MethodHandle libraryVersion) {
        try {
            return getString((MemorySegment) libraryVersion.invokeExact());
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    /** "v1.5.5" */
    protected static void checkVersion(String version) throws IllegalArgumentException {
        String[] parts = version.startsWith("v") ? version.substring(1).split("\\.") : version.split("\\.");
        int major;
        int minor;
        try {
            major = Integer.parseInt(parts[0]);
            minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Unrecognised DuckDB version " + version);
        }
        if (major < MIN_MAJOR || (major == MIN_MAJOR && minor < MIN_MINOR)) {
            throw new IllegalArgumentException("DuckDB " + version + " is too old, "
                    + MIN_MAJOR + "." + MIN_MINOR + " or newer is required");
        }
    }

    private static MethodHandle fn(SymbolLookup lookup, String name, MemoryLayout ret, MemoryLayout... args) {
        return LINKER.downcallHandle(find(lookup, name), FunctionDescriptor.of(ret, args));
    }

    private static MethodHandle fnVoid(SymbolLookup lookup, String name, MemoryLayout... args) {
        return LINKER.downcallHandle(find(lookup, name), FunctionDescriptor.ofVoid(args));
    }

    private static MemorySegment find(SymbolLookup lookup, String name) {
        return lookup.find(name)
                .orElseThrow(() -> new IllegalArgumentException("DuckDB library is missing symbol " + name));
    }

}
