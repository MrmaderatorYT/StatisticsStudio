#ifndef DTA_READER_H
#define DTA_READER_H

#include <cstddef>
#include <cstdint>
#include <string>

namespace statengine {

// Storage-type codes used by .dta releases 117 and later.
enum DtaType : int {
    DTA_TYPE_STRL = 32768,
    DTA_TYPE_DOUBLE = 65526,
    DTA_TYPE_FLOAT = 65527,
    DTA_TYPE_LONG = 65528,
    DTA_TYPE_INT = 65529,
    DTA_TYPE_BYTE = 65530
};

// Description of one column in the packed data matrix.
struct DtaColumn {
    int type_code;   // one of DtaType, or 1..2045 for a fixed-width string
    int width;       // bytes this column occupies in every observation
};

// Result of a bulk numeric read.
struct DtaReadResult {
    bool success;
    long rows_read;
    std::string error_message;
};

// Byte width a storage type occupies inside the data matrix.
int dta_storage_width(int type_code);

// True when the type stores a number rather than text.
bool dta_is_numeric(int type_code);

// Reads the numeric columns of a .dta data matrix through mmap.
//
// The file is mapped rather than copied, so only the pages actually touched are
// faulted in; a multi-hundred-megabyte panel therefore costs address space instead
// of heap, and reading a subset of columns does not pay for the rest.
//
// path             file to map
// data_offset      absolute byte offset of the first observation (just past "<data>")
// n_obs            number of observations
// columns          descriptor of every column, in file order
// n_columns        length of `columns`
// wanted           indices into `columns` of the numeric columns to extract
// n_wanted         length of `wanted`
// big_endian       true when the file declares MSF byte order
// out              destination for n_wanted * n_obs doubles, column-major
//
// Missing values are decoded into the same NaN payload encoding the Java layer uses:
// a quiet NaN whose low bits carry 0 for `.` and 1..26 for `.a` through `.z`.
DtaReadResult dta_read_numeric_matrix(const char* path,
                                      long data_offset,
                                      long n_obs,
                                      const DtaColumn* columns,
                                      int n_columns,
                                      const int* wanted,
                                      int n_wanted,
                                      bool big_endian,
                                      double* out);

} // namespace statengine

#endif // DTA_READER_H
