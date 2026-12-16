#include "trusted_devices.hpp"
#include "secure_transport.hpp"
#include <algorithm>
#include <array>
#include <cerrno>
#include <fcntl.h>
#include <sys/file.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <unistd.h>
#include <openssl/rand.h>
#include <openssl/x509.h>

namespace metashare::security {
namespace {
constexpr std::size_t max_peers = 32;
constexpr std::size_t max_file = 4096;
using Key = std::unique_ptr<EVP_PKEY,decltype(&EVP_PKEY_free)>;
struct Bytes {
    std::array<unsigned char,max_file> value{};
    std::size_t size=0;
    ~Bytes() { OPENSSL_cleanse(value.data(),value.size()); }
};
std::string digest(const unsigned char* data,std::size_t size) {
    std::array<unsigned char,32> out{};
    unsigned n=0;
    if(EVP_Digest(data,size,out.data(),&n,EVP_sha256(),nullptr)!=1 || n!=out.size()) return {};
    return hex(out.data(),out.size());
}
bool pin_valid(const std::string& value) {
    return value.size()==64 && value.find_first_not_of("0123456789abcdef")==std::string::npos;
}
std::string public_pin(EVP_PKEY* key) {
    if(!key || EVP_PKEY_base_id(key)!=EVP_PKEY_EC || EVP_PKEY_bits(key)!=256) return {};
    const int len=i2d_PUBKEY(key,nullptr);
    if(len<=0 || len>256) return {};
    std::array<unsigned char,256> out{};
    auto* p=out.data();
    if(i2d_PUBKEY(key,&p)!=len) return {};
    return digest(out.data(),len);
}
bool owned(int fd,mode_t mode) {
    struct stat st{};
    if(fd<0 || fstat(fd,&st)!=0 || st.st_uid!=geteuid() || (st.st_mode&07777)!=mode) return false;
    return mode==0700 ? S_ISDIR(st.st_mode) : (S_ISREG(st.st_mode) && st.st_nlink==1);
}
bool read_file(int dir,const char* name,Bytes& bytes) {
    const int fd=openat(dir,name,O_RDONLY|O_NOFOLLOW|O_CLOEXEC|O_NONBLOCK);
    if(fd<0) return false;
    bool ok=owned(fd,0600);
    while(ok && bytes.size<bytes.value.size()) {
        const auto n=read(fd,bytes.value.data()+bytes.size,bytes.value.size()-bytes.size);
        if(n==0) break;
        if(n<0) { if(errno==EINTR) continue; ok=false; break; }
        bytes.size+=n;
    }
    close(fd);
    return ok && bytes.size && bytes.size<bytes.value.size();
}
bool write_file(int dir,const char* name,const unsigned char* data,std::size_t size) {
    std::array<unsigned char,12> entropy{};
    if(!size || size>=max_file || RAND_bytes(entropy.data(),entropy.size())!=1) return false;
    auto temporary=".pending-"+hex(entropy.data(),entropy.size());
    const int fd=openat(dir,temporary.c_str(),O_WRONLY|O_CREAT|O_EXCL|O_CLOEXEC|O_NOFOLLOW,0600);
    if(fd<0) return false;
    bool ok=owned(fd,0600);
    while(ok && size) {
        const auto n=write(fd,data,size);
        if(n<0 && errno==EINTR) continue;
        if(n<=0) { ok=false; break; }
        data+=n; size-=n;
    }
    ok=ok && fsync(fd)==0;
    ok=(close(fd)==0) && ok;
    if(ok && renameat(dir,temporary.c_str(),dir,name)==0) return fsync(dir)==0;
    unlinkat(dir,temporary.c_str(),0);
    return false;
}
Key load_key(int fd) {
    Bytes bytes;
    Key key(nullptr,EVP_PKEY_free);
    if(!read_file(fd,"identity.p8",bytes)) return key;
    const unsigned char* cursor=bytes.value.data();
    auto* info=d2i_PKCS8_PRIV_KEY_INFO(nullptr,&cursor,bytes.size);
    if(info && cursor==bytes.value.data()+bytes.size) key.reset(EVP_PKCS82PKEY(info));
    PKCS8_PRIV_KEY_INFO_free(info);
    if(key) {
        auto* check=EVP_PKEY_CTX_new(key.get(),nullptr);
        if(!check || EVP_PKEY_check(check)!=1) key.reset();
        EVP_PKEY_CTX_free(check);
    }
    return key;
}
bool new_key(int fd) {
    EVP_PKEY_CTX* gen=EVP_PKEY_CTX_new_id(EVP_PKEY_EC,nullptr);
    EVP_PKEY* key=nullptr;
    bool ok=gen && EVP_PKEY_keygen_init(gen)>0 &&
        EVP_PKEY_CTX_set_ec_paramgen_curve_nid(gen,NID_X9_62_prime256v1)>0 && EVP_PKEY_keygen(gen,&key)>0;
    auto* info=ok?EVP_PKEY2PKCS8(key):nullptr;
    Bytes bytes;
    auto* cursor=bytes.value.data();
    const int size=info?i2d_PKCS8_PRIV_KEY_INFO(info,nullptr):-1;
    ok=size>0 && size<static_cast<int>(max_file) && i2d_PKCS8_PRIV_KEY_INFO(info,&cursor)==size &&
        write_file(fd,"identity.p8",bytes.value.data(),size);
    PKCS8_PRIV_KEY_INFO_free(info);
    EVP_PKEY_free(key); EVP_PKEY_CTX_free(gen);
    return ok;
}
std::string encode(const std::string& host,const std::set<std::string>& peers) {
    if(!pin_valid(host) || peers.size()>max_peers) return {};
    std::string value="MXT2\n"+host+"\n";
    for(const auto& pin:peers) {
        if(!pin_valid(pin) || pin==host) return {};
        value+=pin+"\n";
    }
    const auto check=digest(reinterpret_cast<const unsigned char*>(value.data()),value.size());
    return check.empty()?std::string{}:value+check+"\n";
}
bool read_peers(int dir,const std::string& host,std::set<std::string>& peers) {
    Bytes bytes;
    if(!read_file(dir,"peers",bytes) || bytes.size<135 || (bytes.size-135)%65) return false;
    std::string text(reinterpret_cast<const char*>(bytes.value.data()),bytes.size);
    for(std::size_t i=70;i<text.size()-65;i+=65) peers.emplace(text.substr(i,64));
    return encode(host,peers)==text;
}
}
std::shared_ptr<TrustedDevices> TrustedDevices::create_new(const std::string& directory) {
    return init(directory,true);
}
std::shared_ptr<TrustedDevices> TrustedDevices::load(const std::string& directory) {
    return init(directory,false);
}
std::shared_ptr<TrustedDevices> TrustedDevices::init(const std::string& path,bool create) {
    if(path.empty() || path.front()!='/' || path.back()=='/' || path.find('\0')!=std::string::npos) return {};
    if(create && mkdir(path.c_str(),0700)!=0) return {};
    auto self=std::shared_ptr<TrustedDevices>(new TrustedDevices);
    int dir=self->directory_=open(path.c_str(),O_RDONLY|O_DIRECTORY|O_CLOEXEC|O_NOFOLLOW);
    if(!owned(dir,0700) || flock(dir,LOCK_EX|LOCK_NB)!=0 || (create && !new_key(dir))) return {};
    self->key_=load_key(dir).release();
    self->host_pin_=public_pin(self->key_);
    if(self->host_pin_.empty() || (create && !self->save({})) || !read_peers(dir,self->host_pin_,self->peers_)) return {};
    return self;
}
TrustedDevices::~TrustedDevices() {
    block();
    EVP_PKEY_free(key_);
    if(directory_>=0) close(directory_);
}
void TrustedDevices::block() {
    blocked_=true;
    for(auto& weak:leases_) if(auto lease=weak.lock()) lease->terminate();
}
bool TrustedDevices::intact() {
    if(blocked_) return false;
    std::set<std::string> actual;
    if(owned(directory_,0700) && public_pin(load_key(directory_).get())==host_pin_ &&
        read_peers(directory_,host_pin_,actual) && actual==peers_) return true;
    block();
    return false;
}
bool TrustedDevices::save(const std::set<std::string>& next) {
    const auto data=encode(host_pin_,next);
    if(!data.empty() && write_file(directory_,"peers",reinterpret_cast<const unsigned char*>(data.data()),data.size())) {
        peers_=next;
        return true;
    }
    block();
    return false;
}
std::vector<std::string> TrustedDevices::peers() const {
    std::lock_guard lock(mutex_);
    return {peers_.begin(),peers_.end()};
}
bool TrustedDevices::revoke(const std::string& pin) {
    std::lock_guard lock(mutex_);
    if(!intact() || !peers_.contains(pin)) return false;
    for(auto& weak:leases_) if(auto lease=weak.lock(); lease && lease->pin_==pin) lease->terminate();
    auto next=peers_;
    next.erase(pin);
    return save(next);
}
TrustedDevices::Lease::~Lease() { close(fd_); }
void TrustedDevices::Lease::terminate() {
    if(live_.exchange(false)) shutdown(fd_,SHUT_RDWR); // Including all duplicated descriptors.
}
std::string TrustedDevices::verified_peer(SSL* tls) {
    if(!tls || !SSL_is_server(tls) || !SSL_is_init_finished(tls) || SSL_version(tls)!=TLS1_3_VERSION ||
       SSL_session_reused(tls) || !(SSL_get_verify_mode(tls)&SSL_VERIFY_PEER)) return {};
    auto* cert=SSL_get_peer_certificate(tls);
    auto* key=cert?X509_get0_pubkey(cert):nullptr;
    // Self-signing is NOT authorization. TLS CertificateVerify proves possession;
    // only an approved comparison or an existing pin can grant access.
    const bool valid=cert && key && X509_cmp_current_time(X509_get0_notBefore(cert))<0 &&
        X509_cmp_current_time(X509_get0_notAfter(cert))>0 && X509_verify(cert,key)==1;
    auto pin=valid?public_pin(key):std::string{};
    X509_free(cert);
    return pin;
}
bool TrustedDevices::enroll_approved(SSL* tls,const std::string& expected) {
    const auto pin=verified_peer(tls);
    std::lock_guard lock(mutex_);
    if(pin.empty() || expected!=pin || !intact()) return false;
    if(peers_.contains(pin)) return true;
    if(peers_.size()>=max_peers) return false;
    auto next=peers_; next.insert(pin);
    return save(next);
}
std::shared_ptr<TrustedDevices::Lease> TrustedDevices::authorize(SSL* tls) {
    const auto pin=verified_peer(tls);
    std::lock_guard lock(mutex_);
    if(pin.empty() || !intact() || !peers_.contains(pin)) return {};
    const int fd=fcntl(SSL_get_fd(tls),F_DUPFD_CLOEXEC,0);
    if(fd<0) return {};
    auto lease=std::shared_ptr<Lease>(new Lease(pin,fd));
    std::erase_if(leases_,[](const auto& entry){ return entry.expired(); });
    leases_.emplace_back(lease);
    return lease;
}
} // namespace metashare::security
