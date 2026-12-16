#pragma once

#include <algorithm>
#include <array>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <string_view>

namespace metashare::quality {

using Clock = std::chrono::steady_clock;
using Time = Clock::time_point;

// Fixed storage. Percentiles are nearest rank, in microseconds, over the last
// 128 completed samples; no frame, identifier or input payload is retained.
struct Samples {
    std::array<std::uint32_t, 128> us{};
    std::size_t n = 0;
    void add(Clock::duration delta) {
        const auto value = std::chrono::duration_cast<std::chrono::microseconds>(delta).count();
        if (value < 0 || value > 60'000'000) return;
        us[n++ % us.size()] = static_cast<std::uint32_t>(value);
    }
    std::string summary() const {
        if (!n) return "-";
        auto copy = us;
        const auto size = std::min(n, copy.size());
        std::sort(copy.begin(), copy.begin() + size);
        auto percentile = [&](std::size_t p) {
            return std::to_string(copy[(p * size + 99) / 100 - 1]);
        };
        return percentile(50) + "/" + percentile(95) + "/" + percentile(99) +
               "(n=" + std::to_string(size) + ")";
    }
};

// Correlate via AVPacket::pts; encode() can return zero packets or a
// delayed earlier one. Repeated idle frames have no new capture timestamp.
struct EncodeTimeline {
    struct Start { std::int64_t pts{}; Time at{}; };
    std::array<Start, 32> pending{};
    std::size_t next = 0;
    Samples source_age{}, pixel_age{}, encode{}, source_interval{};
    Time report{};
    std::int64_t source_us = 0;
    std::uint64_t capture_seq{}, last_submitted{}, repeated{}, sent{}, old_samples{}, invalid{};
    std::uint64_t completed{}, unmatched{};
    void capture(std::int64_t timestamp_us) {
        // Count capture deliveries, NOT unique desktop updates. A compositor
        // may deliver identical pixels more than once on a static display.
        if (source_us > 0 && timestamp_us > source_us)
            source_interval.add(std::chrono::microseconds(timestamp_us - source_us));
        source_us = timestamp_us;
        ++capture_seq;
    }
    void submit(std::int64_t pts, Time now) {
        ++sent;
        const bool repeat = capture_seq == last_submitted;
        if (repeat) ++repeated;
        last_submitted = capture_seq;
        if (source_us > 0) {
            const auto t = std::chrono::duration_cast<std::chrono::microseconds>(
                    now.time_since_epoch()).count();
            if (t < source_us) ++invalid;
            else if (t - source_us > 60'000'000) ++old_samples;
            else {
                const auto age = std::chrono::microseconds(t - source_us);
                if (!repeat) source_age.add(age);
                pixel_age.add(age);
            }
        }
        auto& dest = pending[next++ % pending.size()];
        if (dest.at != Time{}) ++unmatched;
        dest = {pts, now};
    }
    void complete(std::int64_t pts, Time now) {
        for (auto& start : pending) {
            if (start.at != Time{} && start.pts == pts) {
                encode.add(now - start.at);
                ++completed;
                start = {};
                return;
            }
        }
    }
    std::string summary() const {
        return "capture_seq=" + std::to_string(capture_seq) +
               " submitted=" + std::to_string(sent) +
               " repeat=" + std::to_string(repeated) +
               " encoded=" + std::to_string(completed) +
               " unmatched=" + std::to_string(unmatched) +
               " over_60s=" + std::to_string(old_samples) +
               " clock_invalid=" + std::to_string(invalid) +
               " p50/95/99_us capture_interval=" + source_interval.summary() +
               " capture_age=" + source_age.summary() +
               " last_capture_age=" + pixel_age.summary() +
               " encode=" + encode.summary();
    }
    bool report_due(Time now) {
        if (report == Time{}) report = now;
        if (now - report < std::chrono::seconds(2)) return false;
        report = now;
        return true;
    }
};

// Same loss thresholds, floor and cooldown as v0.4.2. Only the RTCP
// thread updates this after pipeline setup.
struct RateControl {
    int kbps = 0, ceiling = 0;
    Time last_down{}, clean_since{};
    void reset(int max_kbps, Time now) {
        kbps = ceiling = max_kbps;
        last_down = clean_since = now;
    }
    int update(float pressure, Time now) {
        if (pressure > 0.02f) {
            clean_since = now;
            if (now - last_down >= std::chrono::seconds(2)) {
                kbps = std::max(std::min(2000, ceiling), static_cast<int>(kbps * 0.6f));
                last_down = now;
            }
        } else if (pressure < 0.005f) {
            if (now - clean_since >= std::chrono::seconds(4) && kbps < ceiling) {
                kbps = std::min(ceiling, static_cast<int>(kbps * 1.08f));
                clean_since = now;
            }
        } else {
            clean_since = now;
        }
        return kbps;
    }
};

struct Quality {
    std::uint64_t samples{}, reordered{}, repaired{}, expired{};
    std::optional<float> pressure;
};

// One per media session, guarded by RtpServer::peer_mu_. No reliance on
// synchronized clocks: the NTP middle bits are lookup keys, never durations.
class Feedback {
    struct Reference {
        std::uint32_t lsr = 0;
        Time at{};
    };
    std::array<Reference, 8> refs_{};
    std::size_t index_ = 0;
    bool extended_ = false;
    Time started_{}, last_report_{};
    float loss_{};
    Quality window_{};
    Samples rtt_{}, jitter_{};

    static std::uint32_t read32(const std::uint8_t* p) {
        return (std::uint32_t(p[0]) << 24) | (std::uint32_t(p[1]) << 16) |
               (std::uint32_t(p[2]) << 8) | p[3];
    }

  public:
    void reset(bool extended, Time now) {
        *this = {};
        extended_ = extended;
        started_ = now;
    }
    void sent(std::uint32_t lsr, Time now) {
        refs_[index_++ % refs_.size()] = {lsr, now};
    }
    // Caller has already checked authenticated origin, RTCP header, length
    // and expected video SSRC. block points to the first report block.
    bool report(const std::uint8_t* block, std::size_t length, Time now) {
        if (extended_) {
            if (length != 44 || read32(block + 24) != 0x4d585131u) return false;
            const std::uint64_t total = read32(block + 28);
            const std::uint64_t reordered = read32(block + 32);
            const std::uint64_t repaired = read32(block + 36);
            const std::uint64_t expired = read32(block + 40);
            if (reordered + repaired + expired > total) return false;
            window_.samples += total;
            window_.reordered += reordered;
            window_.repaired += repaired;
            window_.expired += expired;
        } else if (length != 24) {
            return false;
        }
        loss_ = static_cast<float>(block[4]) / 256.0f;
        last_report_ = now;
        const auto lsr = read32(block + 16);
        if (lsr != 0) {
            const auto dlsr = std::chrono::nanoseconds(
                std::uint64_t(read32(block + 20)) * 1'000'000'000ULL / 65536ULL);
            for (auto& ref : refs_) {
                if (ref.lsr != lsr) continue;
                const auto elapsed = now - ref.at;
                if (elapsed >= dlsr && elapsed <= std::chrono::seconds(6)) {
                    rtt_.add(elapsed - dlsr);
                    ref.lsr = 0; // never count a replayed timing sample twice
                }
                break;
            }
        }
        if (extended_) {
            jitter_.add(std::chrono::microseconds(
                std::uint64_t(read32(block + 12)) * 1'000'000ULL / 90000ULL));
        }
        return true;
    }
    Quality take(Time now, float repair_fraction, bool dropped) {
        auto result = window_;
        window_ = {};
        const bool fresh = last_report_ != Time{} && now - last_report_ < std::chrono::seconds(2);
        if (extended_ && fresh) {
            if (result.samples)
                result.pressure = static_cast<float>(result.repaired + result.expired) /
                                  static_cast<float>(result.samples);
            // No fresh sample means hold, not "clean link". A report may
            // straddle the first detected gap rather than its repair deadline.
        } else if (!extended_ || now - started_ >= std::chrono::seconds(2)) {
            if (fresh || repair_fraction > 0.0f)
                result.pressure = std::max(fresh ? loss_ : 0.0f, repair_fraction);
        }
        if (dropped) result.pressure = std::max(result.pressure.value_or(0.0f), 0.1f);
        return result;
    }
    float loss() const { return loss_; }
    std::string rtt() const { return rtt_.summary(); }
    std::string jitter() const { return jitter_.summary(); }
};
}  // namespace metashare::quality
