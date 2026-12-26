// What src/speech/hear.rs calls of whisper.cpp: its parameters are long
// structs by value, which are better filled where its header is.
#include "whisper.h"

#include <cstring>
#include <string>

#include "aneforge/whisper-aneforge.h"

// whisper.cpp's encoder for the Neural Engine, turned on by an environment
// variable that names a program's own model: not in the app
extern "C" {
whisper_aneforge_context * whisper_aneforge_init(const char *) { return nullptr; }
void whisper_aneforge_encode(whisper_aneforge_context *, int64_t, int64_t, const float *, float *) {}
void whisper_aneforge_free(whisper_aneforge_context *) {}
}

extern "C" whisper_context * hls_hear_open(const char * model) {
    // the log has what is heard in it
    whisper_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    return whisper_init_from_file_with_params(model, whisper_context_default_params());
}

/// Writes what is said in `samples` (16 kHz) to `said`, of `room` bytes with its NUL; false when it cannot be told.
extern "C" bool hls_hear(whisper_context * context, const float * samples, int count, const char * language, int threads, char * said, size_t room) {
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = language;
    params.n_threads = threads;
    params.no_context = true;
    params.no_timestamps = true;
    params.print_progress = params.print_realtime = params.print_timestamps = params.print_special = false;
    // one answer: what is hard to hear is to be made again, not guessed at
    params.temperature_inc = 0;
    if (whisper_full(context, params, samples, count) != 0) return false;
    std::string all;
    for (int i = 0; i < whisper_full_n_segments(context); i++) all += whisper_full_get_segment_text(context, i);
    std::strncpy(said, all.c_str(), room - 1);
    said[room - 1] = 0;
    return true;
}

extern "C" void hls_hear_close(whisper_context * context) { whisper_free(context); }
