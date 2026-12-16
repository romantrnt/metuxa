#include "rtp_server.hpp"
#include "trusted_devices.hpp"
#include <cassert>
#include <chrono>
#include <iostream>
#include <filesystem>
#include <thread>
#include <sys/stat.h>

using namespace metashare;
using namespace std::chrono_literals;
int main(int argc,char** argv) {
    assert(argc==4);
    const std::string mode(argv[1]), path(argv[2]), address(argv[3]);
    assert(address=="127.0.0.1" || address=="::1");
    auto peers=mode=="new"?security::TrustedDevices::create_new(path):security::TrustedDevices::load(path);
    if(mode=="blocked") { assert(!peers); return 0; }
    assert(peers && !security::TrustedDevices::create_new(path) && !security::TrustedDevices::load(path));
    assert(!security::TrustedDevices::load("relative"));
    assert(!peers->revoke("") && !peers->revoke(peers->host_pin()));
    struct stat info{};
    for(const auto& file:{"/identity.p8","/peers"}) {
        assert(stat((path+file).c_str(),&info)==0 && (info.st_mode&0777)==0600);
    }
    std::string err;
    assert(!security::ServerCredentials::remembering({},err));
    auto credentials=security::ServerCredentials::remembering(peers,err);
    assert(credentials && credentials->pairing_code().empty() && !credentials->authenticate(""));
    auto gate=std::make_shared<security::PairingGate>([](const std::string& line) {
        if(line.find("pairing_request")!=std::string::npos) {
            assert(line.find("\"remember\":true")!=std::string::npos);
            std::cout<<line<<std::endl;
        }
        return true;
    });
    credentials->set_pairing_gate(gate);
    assert(gate->arm(true) && !gate->reserve(false));
    RtpServer server;
    server.set_security(credentials);
    server.set_listener(*net::Endpoint::numeric(address));
    server.set_video_format({640,360,30,1,proto::Codec::kH264});
    assert(server.start(0,err));
    // Synthetic host public SPKI and current certificate hashes travel over a
    // private pipe to validate key continuity; no raw key material leaves TLS.
    std::cout<<server.bound_port()<<" "<<peers->host_pin()<<" "<<credentials->fingerprint()<<std::endl;
    std::string cmd;
    while(std::getline(std::cin,cmd)) {
        if(cmd=="STOP") break;
        if(cmd=="COUNT") std::cout<<peers->peers().size()<<std::endl;
        else if(cmd=="REVOKE") {
            auto enrolled=peers->peers();
            assert(enrolled.size()==1 && peers->revoke(enrolled.front()));
            for(int i=0;i<200 && server.peer_count()!=0;++i) std::this_thread::sleep_for(10ms);
            assert(server.peer_count()==0);
            std::cout<<"REMOVED"<<std::endl;
        } else if(cmd.starts_with("ACCEPT ")) assert(gate->decide(cmd.substr(7),true));
        else if(cmd.starts_with("DENY ")) assert(gate->decide(cmd.substr(5),false));
        else assert(false);
    }
    gate->close();
    server.stop();
}
