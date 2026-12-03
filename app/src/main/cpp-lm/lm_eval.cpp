// SPDX-License-Identifier: GPL-3.0-only
// Host tool: reads lines "prefix \t cand1 \t cand2 ..." from stdin, prints "lp1 \t lp2 ..." and timing to stderr.
// Usage: lm_eval model.gguf [threads] < in.tsv > out.tsv
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <iostream>
#include <sstream>

#include "lm_scorer.h"

int main(int argc, char ** argv) {
    if (argc < 2) { fprintf(stderr, "usage: %s model.gguf [threads]\n", argv[0]); return 1; }
    std::string err;
    LmScorer * s = lm_load(argv[1], argc > 2 ? atoi(argv[2]) : 4, 512, &err);
    if (!s) { fprintf(stderr, "load failed: %s\n", err.c_str()); return 1; }
    std::string line; long n = 0; double total_ms = 0, worst = 0;
    while (std::getline(std::cin, line)) {
        std::vector<std::string> f; std::stringstream ss(line); std::string x;
        while (std::getline(ss, x, '\t')) f.push_back(x);
        if (f.empty()) { printf("\n"); continue; }
        std::string prefix = f[0];
        std::vector<std::string> cands(f.begin() + 1, f.end());
        std::vector<float> out;
        auto t0 = std::chrono::steady_clock::now();
        lm_score(s, prefix, cands, out);
        double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        total_ms += ms; worst = std::max(worst, ms); n++;
        for (size_t i = 0; i < out.size(); i++) printf(i ? "\t%.4f" : "%.4f", out[i]);
        printf("\n");
    }
    fprintf(stderr, "calls=%ld avg_ms=%.2f worst_ms=%.2f\n", n, n ? total_ms / n : 0, worst);
    lm_free(s);
}
