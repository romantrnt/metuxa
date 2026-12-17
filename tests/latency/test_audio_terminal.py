#!/usr/bin/env python3
"""Run the production PipeWire terminal-read bodies against a synthetic PCM ring.

The default run needs neither PipeWire nor a device. Pass SOURCE INCLUDE_DIR
only to compare a separate local checkout. No audio is played or captured.
"""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

if len(sys.argv) not in (1, 3):
    raise SystemExit("usage: test_audio_terminal.py [PIPEWIRE_AUDIO_CPP AUDIO_SOURCE_INCLUDE_DIR]")
srcdir = Path(__file__).resolve().parents[2] / "src/streamer"
source_file, include = (Path(sys.argv[1]), Path(sys.argv[2])) if len(sys.argv) == 3 else (
    srcdir / "pipewire_audio_source.cpp", srcdir)
source = source_file.read_text(encoding="utf-8")
state=source[source.index('void PipeWireAudioSource::on_state_changed'):source.index('void PipeWireAudioSource::stop()')]
read=source[source.index('int PipeWireAudioSource::next_chunk'):source.index('}  // namespace metashare')]
assert 'PW_STREAM_STATE_UNCONNECTED' in state and 'cv_.wait_for' in read
prologue=r'''
#include "audio_source.hpp"
#include <algorithm>
#include <array>
#include <atomic>
#include <cassert>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <future>
#include <iostream>
#include <mutex>
#include <vector>
using metashare::kAudioFrameMs;
using metashare::AudioFormat;
using namespace std::chrono_literals;
enum PipeWireFixtureState { PW_STREAM_STATE_ERROR=-1, PW_STREAM_STATE_UNCONNECTED, PW_STREAM_STATE_CONNECTING, PW_STREAM_STATE_PAUSED, PW_STREAM_STATE_STREAMING };
struct PipeWireAudioSource {
    std::mutex mu_;
    std::condition_variable cv_;
    AudioFormat fmt_{};
    std::vector<std::int16_t> buffer_,loan_;
    std::size_t read_pos_=0,buffered_samples_=0;
    std::int64_t pts_usec_=100'000;
    std::atomic<bool> running_{true},ready_{false},failed_{false};
    PipeWireAudioSource(int channels,int size,bool wrap) {
        fmt_.channels=channels;
        buffer_.resize(fmt_.sample_rate*channels/20);
        read_pos_=wrap?buffer_.size()-2*channels:0;
        buffered_samples_=size;
        for(int i=0;i<size;i++) buffer_[(read_pos_+i)%buffer_.size()]=static_cast<std::int16_t>(i);
    }
    void on_state_changed(int old_state,int state);
    int next_chunk(const std::int16_t**,std::int64_t&);
};
'''
run=r'''
int main(){
    unsigned failure_tail=0,ok_tail=0,full_tail=0;
    for(int channels : {1,2}) {
        const int want=kAudioFrameMs*48000*channels/1000;
        for(int state : {PW_STREAM_STATE_ERROR,PW_STREAM_STATE_UNCONNECTED}){
            for(int n=0;n<want;n+=channels){
                PipeWireAudioSource s(channels,n,true);
                s.on_state_changed(PW_STREAM_STATE_STREAMING,state);
                const std::int16_t* audio=nullptr; std::int64_t pts=-1;
                assert(s.failed_ && !s.running_);
                const int result=s.next_chunk(&audio,pts);
                assert(!audio && pts==-1);
                if(result==-1)++ok_tail;
                else if(result==0)++failure_tail;
                else assert(false);
            }
            for(int residual : {0,channels,43*channels,want-channels}) {
                // Complete chunks must still be reported and physically wrap
                // correctly; a residual sample never becomes spurious PCM.
                PipeWireAudioSource s(channels,want*2+residual,true);
                s.on_state_changed(PW_STREAM_STATE_STREAMING,state);
                for(unsigned audio_chunk=0;audio_chunk<2;audio_chunk++){
                    const std::int16_t* audio=nullptr;std::int64_t pts=-1;
                    assert(s.next_chunk(&audio,pts)==want);
                    assert(pts==100'000+audio_chunk*10'000);
                    for(int i=0;i<want;i++)assert(audio[i]==static_cast<std::int16_t>(i+want*audio_chunk));
                    ++full_tail;
                }
                const std::int16_t* audio=nullptr;std::int64_t pts=-1;
                const int result=s.next_chunk(&audio,pts);
                assert(!audio && pts==-1);
                if(result==-1)++ok_tail;
                else if(result==0)++failure_tail;
                else assert(false);
            }
        }
    }
    // Active starvation is not a terminal source event. Keep timed wait and
    // the retry behavior for an active source which just has a short quantum.
    {
        PipeWireAudioSource live(2,40,true);
        live.on_state_changed(PW_STREAM_STATE_STREAMING,PW_STREAM_STATE_PAUSED);
        const auto begin = std::chrono::steady_clock::now();
        const std::int16_t* audio=nullptr;std::int64_t pts=-1;
        assert(live.next_chunk(&audio,pts)==0 && !audio);
        assert(std::chrono::steady_clock::now()-begin>=150ms);
    }
    {
        PipeWireAudioSource waiting(2,40,true);
        std::promise<void> entered;
        auto ready=entered.get_future();
        auto read=std::async(std::launch::async,[&] {
            const std::int16_t* audio=nullptr;std::int64_t pts=-1;
            entered.set_value();
            return waiting.next_chunk(&audio,pts);
        });
        ready.get();
        assert(read.wait_for(5ms)==std::future_status::timeout);
        waiting.on_state_changed(PW_STREAM_STATE_STREAMING,PW_STREAM_STATE_ERROR);
        assert(read.wait_for(500ms)==std::future_status::ready);
        if(read.get()==-1)++ok_tail;
        else ++failure_tail;
    }

    unsigned would_spin=0;
    {
        PipeWireAudioSource short_end(2,262,true);
        short_end.on_state_changed(PW_STREAM_STATE_STREAMING,PW_STREAM_STATE_UNCONNECTED);
        const auto begin=std::chrono::steady_clock::now();
        while(would_spin<1'000'000){
            const std::int16_t* audio=nullptr;std::int64_t pts=-1;
            if(short_end.next_chunk(&audio,pts)<0)break;
            ++would_spin;
        }
        const auto elapsed=std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now()-begin).count();
        std::cout<<"terminal main-like loop retries="<<would_spin<<" time_us="<<elapsed<<"\n";
    }
    std::cout<<"terminal correctly ended="<<ok_tail<<" spuriously retry="<<failure_tail<<" complete PCM tails="<<full_tail<<"\n";
    return (failure_tail||would_spin)?1:0;
}
'''
with tempfile.TemporaryDirectory() as d:
    code,bin=Path(d)/'main.cpp',Path(d)/'test'
    code.write_text(prologue+state+read+run)
    subprocess.run([os.environ.get('CXX', 'g++'),'-O2','-std=c++20','-Wall','-Wextra','-Werror','-pthread','-I'+str(include),str(code),'-o',str(bin)],check=True)
    result=subprocess.run([str(bin)],timeout=3)
    sys.exit(result.returncode)
