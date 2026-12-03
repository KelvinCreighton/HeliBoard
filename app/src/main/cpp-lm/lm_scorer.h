// SPDX-License-Identifier: GPL-3.0-only
// Tiny wrapper around llama.cpp that answers one question quickly:
//   "how likely is each of these candidate words as the next word after this text?"
#pragma once
#include <string>
#include <vector>

struct LmScorer;

// Loads a GGUF model. Returns nullptr on failure (message in *err if given).
LmScorer * lm_load(const char * path, int n_threads, int n_ctx, std::string * err);
void lm_free(LmScorer * s);

// prefix: text before the word being typed (no trailing space needed; may be empty = start of text).
// candidates: the words to compare. out: sum of token log-probabilities of " "+candidate given prefix.
// The KV cache of the prefix is reused between calls when the new prefix extends the previous one.
// Returns false on error.
bool lm_score(LmScorer * s, const std::string & prefix, const std::vector<std::string> & candidates,
              std::vector<float> & out);

// stats of the last call, for benchmarking
struct LmStats { int prefix_tokens_decoded; int prefix_tokens_reused; int candidate_tokens; };
LmStats lm_last_stats(const LmScorer * s);
