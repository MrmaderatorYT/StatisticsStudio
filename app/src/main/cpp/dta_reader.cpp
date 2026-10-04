#include "dta_reader.h"

#include <cerrno>
#include <cmath>
#include <cstring>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace statengine {

namespace {

// Quiet NaN carrying the missing-value code in its low bits, matching
// StatMissingValue on the Java side: 0 means `.`, 1..26 mean `.a` .. `.z`.
constexpr uint64_t kQuietNan = 0x7FF8000000000000ULL;

inline double missing_value(int letter_index) {
    uint64_t bits = kQuietNan;
    if (letter_index >= 0 && letter_index < 26) {
        bits |= static_cast<uint64_t>(letter_index + 1);
    }
    double out;
    std::memcpy(&out, &bits, sizeof(out));
    return out;
}

inline double system_missing() {
    return missing_value(-1);
}

// Validity bounds and reserved missing ranges from the .dta specification.
constexpr int64_t kByteMissingBase = 101;
constexpr int64_t kIntMissingBase = 32741;
constexpr int64_t kLongMissingBase = 2147483621LL;
constexpr uint32_t kFloatMissingBase = 0x7F000000u;
constexpr uint32_t kFloatMissingStep = 0x00000800u;
constexpr uint64_t kDoubleMissingBase = 0x7FE0000000000000ULL;
constexpr uint64_t kDoubleMissingStep = 0x0000100000000000ULL;

inline uint16_t load_u16(const uint8_t* p, bool big_endian) {
    return big_endian ? static_cast<uint16_t>((p[0] << 8) | p[1])
                      : static_cast<uint16_t>((p[1] << 8) | p[0]);
}

inline uint32_t load_u32(const uint8_t* p, bool big_endian) {
    if (big_endian) {
        return (static_cast<uint32_t>(p[0]) << 24) | (static_cast<uint32_t>(p[1]) << 16) |
               (static_cast<uint32_t>(p[2]) << 8) | static_cast<uint32_t>(p[3]);
    }
    return (static_cast<uint32_t>(p[3]) << 24) | (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[1]) << 8) | static_cast<uint32_t>(p[0]);
}

inline uint64_t load_u64(const uint8_t* p, bool big_endian) {
    uint64_t v = 0;
    if (big_endian) {
        for (int i = 0; i < 8; ++i) v = (v << 8) | p[i];
    } else {
        for (int i = 7; i >= 0; --i) v = (v << 8) | p[i];
    }
    return v;
}

inline double decode_byte(const uint8_t* p) {
    int8_t raw = static_cast<int8_t>(*p);
    if (raw >= kByteMissingBase) {
        return missing_value(static_cast<int>(raw - kByteMissingBase) - 1);
    }
    return static_cast<double>(raw);
}

inline double decode_int(const uint8_t* p, bool big_endian) {
    int16_t raw = static_cast<int16_t>(load_u16(p, big_endian));
    if (raw >= kIntMissingBase) {
        return missing_value(static_cast<int>(raw - kIntMissingBase) - 1);
    }
    return static_cast<double>(raw);
}

inline double decode_long(const uint8_t* p, bool big_endian) {
    int32_t raw = static_cast<int32_t>(load_u32(p, big_endian));
    if (raw >= kLongMissingBase) {
        return missing_value(static_cast<int>(raw - kLongMissingBase) - 1);
    }
    return static_cast<double>(raw);
}

inline double decode_float(const uint8_t* p, bool big_endian) {
    uint32_t bits = load_u32(p, big_endian);
    float raw;
    std::memcpy(&raw, &bits, sizeof(raw));
    if (std::isnan(raw)) return system_missing();
    if (bits >= kFloatMissingBase && (bits & 0x80000000u) == 0) {
        uint32_t delta = bits - kFloatMissingBase;
        if (delta == 0) return system_missing();
        if (delta % kFloatMissingStep == 0) {
            uint32_t idx = delta / kFloatMissingStep;
            if (idx >= 1 && idx <= 26) return missing_value(static_cast<int>(idx) - 1);
        }
        return system_missing();
    }
    return static_cast<double>(raw);
}

inline double decode_double(const uint8_t* p, bool big_endian) {
    uint64_t bits = load_u64(p, big_endian);
    double raw;
    std::memcpy(&raw, &bits, sizeof(raw));
    if (std::isnan(raw)) return system_missing();
    if (bits >= kDoubleMissingBase && (bits & 0x8000000000000000ULL) == 0) {
        uint64_t delta = bits - kDoubleMissingBase;
        if (delta == 0) return system_missing();
        if (delta % kDoubleMissingStep == 0) {
            uint64_t idx = delta / kDoubleMissingStep;
            if (idx >= 1 && idx <= 26) return missing_value(static_cast<int>(idx) - 1);
        }
        return system_missing();
    }
    return raw;
}

// RAII wrapper so a mapping is always released, including on an early return.
class MappedFile {
public:
    MappedFile() = default;

    ~MappedFile() {
        if (data_ != nullptr && data_ != MAP_FAILED) {
            ::munmap(data_, static_cast<size_t>(size_));
        }
        if (fd_ >= 0) {
            ::close(fd_);
        }
    }

    MappedFile(const MappedFile&) = delete;
    MappedFile& operator=(const MappedFile&) = delete;

    bool open(const char* path, std::string& error) {
        fd_ = ::open(path, O_RDONLY);
        if (fd_ < 0) {
            error = std::string("cannot open file: ") + std::strerror(errno);
            return false;
        }
        struct stat st{};
        if (::fstat(fd_, &st) != 0) {
            error = std::string("cannot stat file: ") + std::strerror(errno);
            return false;
        }
        size_ = static_cast<int64_t>(st.st_size);
        if (size_ <= 0) {
            error = "file is empty";
            return false;
        }
        void* p = ::mmap(nullptr, static_cast<size_t>(size_), PROT_READ, MAP_PRIVATE, fd_, 0);
        if (p == MAP_FAILED) {
            error = std::string("mmap failed: ") + std::strerror(errno);
            return false;
        }
        data_ = static_cast<uint8_t*>(p);

        // The data matrix is consumed front to back, so tell the kernel to read ahead.
        ::madvise(data_, static_cast<size_t>(size_), MADV_SEQUENTIAL);
        return true;
    }

    const uint8_t* data() const { return data_; }
    int64_t size() const { return size_; }

private:
    int fd_ = -1;
    uint8_t* data_ = nullptr;
    int64_t size_ = 0;
};

} // namespace

int dta_storage_width(int type_code) {
    switch (type_code) {
        case DTA_TYPE_BYTE: return 1;
        case DTA_TYPE_INT: return 2;
        case DTA_TYPE_LONG: return 4;
        case DTA_TYPE_FLOAT: return 4;
        case DTA_TYPE_DOUBLE: return 8;
        case DTA_TYPE_STRL: return 8;
        default:
            if (type_code >= 1 && type_code <= 2045) return type_code;
            return -1;
    }
}

bool dta_is_numeric(int type_code) {
    switch (type_code) {
        case DTA_TYPE_BYTE:
        case DTA_TYPE_INT:
        case DTA_TYPE_LONG:
        case DTA_TYPE_FLOAT:
        case DTA_TYPE_DOUBLE:
            return true;
        default:
            return false;
    }
}

DtaReadResult dta_read_numeric_matrix(const char* path,
                                      long data_offset,
                                      long n_obs,
                                      const DtaColumn* columns,
                                      int n_columns,
                                      const int* wanted,
                                      int n_wanted,
                                      bool big_endian,
                                      double* out) {
    DtaReadResult result{};
    result.success = false;
    result.rows_read = 0;

    if (path == nullptr || columns == nullptr || out == nullptr || n_obs < 0) {
        result.error_message = "invalid arguments";
        return result;
    }

    MappedFile file;
    if (!file.open(path, result.error_message)) {
        return result;
    }

    // Byte offset of every column within one observation, computed once.
    std::vector<int64_t> offsets(static_cast<size_t>(n_columns));
    int64_t row_width = 0;
    for (int c = 0; c < n_columns; ++c) {
        offsets[static_cast<size_t>(c)] = row_width;
        int w = columns[c].width > 0 ? columns[c].width : dta_storage_width(columns[c].type_code);
        if (w <= 0) {
            result.error_message = "unknown storage type in column " + std::to_string(c);
            return result;
        }
        row_width += w;
    }

    const int64_t needed = static_cast<int64_t>(n_obs) * row_width;
    if (data_offset < 0 || data_offset + needed > file.size()) {
        result.error_message = "data section runs past the end of the file";
        return result;
    }

    const uint8_t* base = file.data() + data_offset;

    // One pass per requested column: each pass walks the file with a fixed stride,
    // which keeps the access pattern predictable for the prefetcher even though the
    // matrix itself is stored row-major.
    for (int w = 0; w < n_wanted; ++w) {
        const int col = wanted[w];
        if (col < 0 || col >= n_columns) {
            result.error_message = "requested column out of range";
            return result;
        }
        const DtaColumn& desc = columns[col];
        if (!dta_is_numeric(desc.type_code)) {
            result.error_message = "requested column is not numeric";
            return result;
        }

        double* dst = out + static_cast<int64_t>(w) * n_obs;
        const uint8_t* p = base + offsets[static_cast<size_t>(col)];

        switch (desc.type_code) {
            case DTA_TYPE_BYTE:
                for (long i = 0; i < n_obs; ++i, p += row_width) {
                    dst[i] = decode_byte(p);
                }
                break;
            case DTA_TYPE_INT:
                for (long i = 0; i < n_obs; ++i, p += row_width) {
                    dst[i] = decode_int(p, big_endian);
                }
                break;
            case DTA_TYPE_LONG:
                for (long i = 0; i < n_obs; ++i, p += row_width) {
                    dst[i] = decode_long(p, big_endian);
                }
                break;
            case DTA_TYPE_FLOAT:
                for (long i = 0; i < n_obs; ++i, p += row_width) {
                    dst[i] = decode_float(p, big_endian);
                }
                break;
            case DTA_TYPE_DOUBLE:
                for (long i = 0; i < n_obs; ++i, p += row_width) {
                    dst[i] = decode_double(p, big_endian);
                }
                break;
            default:
                result.error_message = "unsupported numeric storage type";
                return result;
        }
    }

    result.success = true;
    result.rows_read = n_obs;
    return result;
}

} // namespace statengine
