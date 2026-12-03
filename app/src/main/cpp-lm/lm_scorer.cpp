// SPDX-License-Identifier: GPL-3.0-only
#include "lm_scorer.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <mutex>

#include "llama.h"

struct LmScorer {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    int n_vocab = 0;
    int n_ctx = 0;
    std::vector<llama_token> cached;      // tokens currently in the KV cache (sequence 0)
    std::vector<float> last_logits;       // logits after the last cached token
    LmStats stats{0, 0, 0};
    std::mutex mu;
};

static const int MAX_CANDS = 8;   // candidates scored in one forward pass; more are processed in chunks

static void silent_log(enum ggml_log_level, const char *, void *) {}

static std::vector<llama_token> tokenize(const llama_vocab * vocab, const std::string & text) {
    std::vector<llama_token> toks(text.size() + 8);
    int n = llama_tokenize(vocab, text.c_str(), (int) text.size(), toks.data(), (int) toks.size(), false, false);
    if (n < 0) { toks.resize(-n); n = llama_tokenize(vocab, text.c_str(), (int) text.size(), toks.data(), (int) toks.size(), false, false); }
    toks.resize(std::max(n, 0));
    return toks;
}

LmScorer * lm_load(const char * path, int n_threads, int n_ctx, std::string * err) {
    static std::once_flag once;
    std::call_once(once, [] { llama_log_set(silent_log, nullptr); llama_backend_init(); });
    llama_model_params mp = llama_model_default_params();
    llama_model * model = llama_model_load_from_file(path, mp);
    if (!model) { if (err) *err = "cannot load model"; return nullptr; }
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = n_ctx; cp.n_batch = 256; cp.n_ubatch = 256; cp.n_seq_max = MAX_CANDS + 1; cp.kv_unified = true;
    cp.n_threads = n_threads; cp.n_threads_batch = n_threads;
    llama_context * ctx = llama_init_from_model(model, cp);
    if (!ctx) { llama_model_free(model); if (err) *err = "cannot create context"; return nullptr; }
    auto * s = new LmScorer();
    s->model = model; s->ctx = ctx; s->vocab = llama_model_get_vocab(model);
    s->n_vocab = llama_vocab_n_tokens(s->vocab); s->n_ctx = n_ctx;
    s->last_logits.resize(s->n_vocab);
    return s;
}

void lm_free(LmScorer * s) {
    if (!s) return;
    llama_free(s->ctx); llama_model_free(s->model); delete s;
}

LmStats lm_last_stats(const LmScorer * s) { return s->stats; }

static double log_prob(const float * logits, int n_vocab, llama_token tok) {
    float mx = logits[0];
    for (int i = 1; i < n_vocab; i++) mx = std::max(mx, logits[i]);
    double sum = 0;
    for (int i = 0; i < n_vocab; i++) sum += std::exp((double) logits[i] - mx);
    return (double) logits[tok] - mx - std::log(sum);
}

// decodes `toks` as the continuation of the cached sequence; if want_all, logits of every token are kept in order
static bool decode(LmScorer * s, const std::vector<llama_token> & toks, int start_pos, bool want_all) {
    const int n = (int) toks.size();
    llama_batch b = llama_batch_init(n, 0, 1);
    b.n_tokens = n;
    for (int i = 0; i < n; i++) {
        b.token[i] = toks[i]; b.pos[i] = start_pos + i; b.n_seq_id[i] = 1; b.seq_id[i][0] = 0;
        b.logits[i] = (want_all || i == n - 1) ? 1 : 0;
    }
    int rc = llama_decode(s->ctx, b);
    llama_batch_free(b);
    return rc == 0;
}

bool lm_score(LmScorer * s, const std::string & prefix, const std::vector<std::string> & candidates, std::vector<float> & out) {
    std::lock_guard<std::mutex> lock(s->mu);
    out.assign(candidates.size(), -1e9f);
    llama_memory_t mem = llama_get_memory(s->ctx);

    // 1. prefix tokens: [BOS] + text. (The document-separator token mimics the start of a training document.)
    std::vector<llama_token> ptoks;
    llama_token bos = llama_vocab_bos(s->vocab);
    if (bos >= 0) ptoks.push_back(bos);
    else ptoks.push_back(0);
    if (!prefix.empty()) { auto t = tokenize(s->vocab, prefix); ptoks.insert(ptoks.end(), t.begin(), t.end()); }
    if ((int) ptoks.size() > s->n_ctx - 32) ptoks.erase(ptoks.begin() + 1, ptoks.end() - (s->n_ctx - 33));

    // 2. reuse the longest common prefix with the cache, but always re-decode at least the last token (need its logits)
    size_t common = 0;
    while (common < ptoks.size() && common < s->cached.size() && ptoks[common] == s->cached[common]) common++;
    if (common >= ptoks.size()) common = ptoks.size() - 1;
    // we only have logits for the very last cached token, so if the cache was longer than `common` we must redo from `common`
    if (common < s->cached.size()) { llama_memory_seq_rm(mem, 0, (llama_pos) common, -1); s->cached.resize(common); }
    std::vector<llama_token> todo(ptoks.begin() + common, ptoks.end());
    if (!decode(s, todo, (int) common, false)) { llama_memory_clear(mem, true); s->cached.clear(); return false; }
    s->cached = ptoks;
    const float * lg = llama_get_logits_ith(s->ctx, -1);
    if (!lg) return false;
    std::memcpy(s->last_logits.data(), lg, sizeof(float) * s->n_vocab);
    s->stats = {(int) todo.size(), (int) common, 0};

    // 3. candidates, MAX_CANDS at a time in ONE forward pass: every candidate gets its own sequence that shares the
    //    cached prefix (copy is metadata-only with a unified KV cache); candidate tokens are decoded together.
    const int L = (int) ptoks.size();
    for (size_t base = 0; base < candidates.size(); base += MAX_CANDS) {
        const size_t cnt = std::min<size_t>(MAX_CANDS, candidates.size() - base);
        std::vector<std::vector<llama_token>> cts(cnt);
        int total = 0;
        for (size_t k = 0; k < cnt; k++) {
            const std::string text = (prefix.empty() ? "" : " ") + candidates[base + k];
            cts[k] = tokenize(s->vocab, text);
            if (!cts[k].empty()) {
                out[base + k] = (float) log_prob(s->last_logits.data(), s->n_vocab, cts[k][0]);
                total += (int) cts[k].size() - 1;
            }
        }
        s->stats.candidate_tokens += total;
        if (total == 0) continue;
        llama_batch b = llama_batch_init(total, 0, 1);
        b.n_tokens = total;
        std::vector<std::vector<int>> index(cnt);   // batch index of the output for token j of candidate k
        int bi = 0;
        for (size_t k = 0; k < cnt; k++) {
            if (cts[k].size() < 2) continue;
            llama_memory_seq_cp(mem, 0, (llama_seq_id) (k + 1), 0, L);
            for (size_t j = 0; j + 1 < cts[k].size(); j++) {
                b.token[bi] = cts[k][j]; b.pos[bi] = L + (int) j; b.n_seq_id[bi] = 1; b.seq_id[bi][0] = (llama_seq_id) (k + 1);
                b.logits[bi] = 1; index[k].push_back(bi); bi++;
            }
        }
        const int rc = llama_decode(s->ctx, b);
        llama_batch_free(b);
        for (size_t k = 0; k < cnt; k++) {
            if (cts[k].size() < 2) continue;
            if (rc == 0) {
                double lp = out[base + k];
                for (size_t j = 1; j < cts[k].size(); j++)
                    lp += log_prob(llama_get_logits_ith(s->ctx, index[k][j - 1]), s->n_vocab, cts[k][j]);
                out[base + k] = (float) lp;
            }
            llama_memory_seq_rm(mem, (llama_seq_id) (k + 1), -1, -1);
        }
    }
    return true;
}
