#include "video_feedback.hpp"
#include <array>
#include <cassert>
#include <iostream>
#include <string>

using namespace metashare::quality;
using namespace std::chrono_literals;
int main() {
    using Block = std::array<std::uint8_t, 44>;
    const Time start = Time{} + 100s;
    std::string name, pct, hex;
    int requested = 0, profiles = 0;
    while (std::cin >> name >> requested >> pct >> hex) {
        assert(hex.size() == 88);
        Block block{};
        for (std::size_t i=0; i<block.size(); i++)
            block[i] = static_cast<std::uint8_t>(std::stoul(hex.substr(2*i,2), nullptr, 16));
        const float demand = float(requested) / 1000;
        Feedback modern, legacy;
        modern.reset(true, start);
        legacy.reset(false, start);
        assert(modern.report(block.data(), 44, start+3s));
        assert(legacy.report(block.data(), 24, start+3s));
        const Quality q = modern.take(start+3100ms, demand, false);
        const auto old = legacy.take(start+3100ms, demand, false);
        assert(q.pressure && old.pressure && q.samples == 1000);
        RateControl before, after;
        before.reset(8000,start);
        after.reset(8000,start);
        int prev = before.update(*old.pressure, start+3100ms);
        int next = after.update(*q.pressure, start+3100ms);
        bool clear = name == "clean" || name.starts_with("reorder");
        assert(prev == (requested == 0 ? 8000 : 4800));
        assert(next == (clear ? 8000 : 4800));
        std::cout << name << " requested=" << requested << " reorder=" << q.reordered
                  << " rtxOnly=" << q.repaired << " expired=" << q.expired
                  << " nackToRTX_us(p50/95/99)=" << pct << " target_kbps=" << prev << "->" << next << '\n';
        assert(!modern.take(start+3200ms, demand, false).pressure);
        assert(*modern.take(start+3400ms, 0, true).pressure >= 0.1f);
        assert(*modern.take(start+5200ms, 0.15f, false).pressure == 0.15f);
        ++profiles;
    }
    assert(profiles == 9);
    Feedback f;
    Block block{};
    f.reset(true,start);
    assert(!f.report(block.data(),24,start));
    assert(!f.report(block.data(),44,start));
    block[24]='M'; block[25]='X'; block[26]='Q'; block[27]='1';
    block[35]=2;
    assert(!f.report(block.data(),44,start));
    block[31]=5;
    block[16]=42; block[21]=0; block[22]=64; // quarter second in 1/65536 seconds
    f.sent(42u<<24,start);
    assert(f.report(block.data(),44,start+267ms));
    assert(f.rtt() == "17000/17000/17000(n=1)");
    assert(f.report(block.data(),44,start+269ms));
    assert(f.rtt() == "17000/17000/17000(n=1)");
    f.reset(true,start+1s);
    assert(f.report(block.data(),44,start+2s));
    assert(f.rtt() == "-");
    Samples stats;
    for(int n=1;n<=200;++n) stats.add(n*1ms);
    assert(stats.summary() == "136000/194000/199000(n=128)");
    std::cout << "Native rate controller, timing, reconnect and malformed RR guards passed\n";
}
