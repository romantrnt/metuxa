#include "rtp_server.hpp"
#include "peer_label.hpp"
#include <cassert>
#include <chrono>
#include <iostream>
#include <thread>

using namespace metashare;
using namespace std::chrono_literals;
int main(int argc, char** argv) {
    using net::Endpoint;
    assert(argc==2);
    for (const char* bad : {"", "0.0.0.0", "::", "::ffff:127.0.0.1", "fe80::1",
                             "fe80::1%0", "fe80::1%1%2", "::1%2", "2001:db8::1",
                             "ff02::fb%1", "example.com", "127.0.0.1%1", "192.0.2.1"})
        assert(!Endpoint::numeric(bad));
    for (const char* invalid : {"fe80::1","fe80::1%0","fe80::1%1%1","::1%7","fe80::1%\"",
                               "127.0.0.1\n","127.0.0.1%7","fe80::abcd%4294967296"})
        assert(!net::valid_peer_label(invalid));
    for (const char* valid : {"127.0.0.1","::1","fe80::123%79"})
        assert(net::valid_peer_label(valid));
    auto route6 = *Endpoint::numeric("fe80::abcd%5");
    auto peer1 = *Endpoint::numeric("fe80::1111%5");
    auto peer2 = *Endpoint::numeric("fe80::1111%6");
    peer1.port(12345); peer2.port(12345);
    assert(route6.accepts(peer1) && !route6.accepts(peer2));
    assert(!peer1.same_peer(peer2) && peer1.same_peer(peer1));
    auto peer3=peer1;
    peer3.port(12346);
    assert(!peer1.same_peer(peer3) && peer1.label()=="fe80::1111%5");
    assert(Endpoint::numeric("fc00:1234::1") && Endpoint::numeric("10.3.0.1"));
    const std::string address(argv[1]);
    assert(address=="127.0.0.1" || address=="::1");
    std::string err;
    auto credentials=security::ServerCredentials::create(err);
    assert(credentials);
    auto gate=std::make_shared<security::PairingGate>([](const std::string& line) {
        if (line.find("pairing_request")!=std::string::npos) std::cout << line << std::endl;
        return true;
    });
    credentials->set_pairing_gate(gate);
    assert(gate->arm());
    RtpServer server;
    server.set_security(credentials);
    server.set_listener(*Endpoint::numeric(address));
    server.set_video_format({640,360,30,1,proto::Codec::kH264});
    std::atomic<int> connections{0};
    server.on_client_state = [&](bool ready) { if (ready) ++connections; };
    assert(server.start(0,err));
    // Private pipe to the test process only, never a debug log.
    std::cout << server.bound_port() << std::endl;
    std::string explicit_approval;
    assert(std::getline(std::cin,explicit_approval));
    assert(gate->decide(explicit_approval,true));
    auto max = std::chrono::steady_clock::now()+12s;
    int sent=0;
    while (std::chrono::steady_clock::now()<max) {
        if (connections>=2 && server.peer_count()==0) break;
        if (server.peer_count()>0 && connections>0) {
            const std::uint8_t frame[]={0,0,0,1,0x65,0xaa,0xbb,static_cast<std::uint8_t>(connections.load())};
            server.broadcast_video(frame,sizeof(frame),++sent*33333LL,true);
        }
        std::this_thread::sleep_for(20ms);
    }
    const bool done = server.peer_count()==0 && connections==2;
    server.stop();
    assert(done && sent>=2);
}
