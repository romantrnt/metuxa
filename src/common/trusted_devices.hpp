// Persistent identities for explicit "remember both devices" pairing only.
// All client pins come from a completed TLS CertificateVerify, never discovery.
#pragma once
#include <atomic>
#include <memory>
#include <mutex>
#include <set>
#include <string>
#include <vector>
#include <openssl/ssl.h>

namespace metashare::security {
class ServerCredentials;
class TrustedDevices final {
  public:
    // Creation is never implicit: losing either file requires a local reset and
    // pairing again. State is never initialized on top of a previous identity.
    static std::shared_ptr<TrustedDevices> create_new(const std::string& directory);
    static std::shared_ptr<TrustedDevices> load(const std::string& directory);
    TrustedDevices(const TrustedDevices&) = delete;
    TrustedDevices& operator=(const TrustedDevices&) = delete;
    ~TrustedDevices();
    const std::string& host_pin() const { return host_pin_; }
    std::vector<std::string> peers() const;
    bool revoke(const std::string& pin);

    class Lease {
      public:
        ~Lease();
        Lease(const Lease&) = delete;
        Lease& operator=(const Lease&) = delete;
        bool current() const { return live_.load(); }
      private:
        friend class TrustedDevices;
        Lease(std::string pin,int fd) : pin_(std::move(pin)), fd_(fd) {}
        void terminate();
        std::string pin_;
        int fd_;
        std::atomic<bool> live_{true};
    };
    // Called by the signaling server, never with a peer-supplied text identity.
    static std::string verified_peer(SSL* tls);
    std::shared_ptr<Lease> authorize(SSL* tls);
    bool enroll_approved(SSL* tls, const std::string& expected);
  private:
    friend class ServerCredentials;
    TrustedDevices() = default;
    static std::shared_ptr<TrustedDevices> init(const std::string&,bool create);
    bool intact();
    void block();
    bool save(const std::set<std::string>& next);
    int directory_ = -1;
    EVP_PKEY* key_ = nullptr;
    std::string host_pin_;
    std::set<std::string> peers_;
    std::vector<std::weak_ptr<Lease>> leases_;
    mutable std::mutex mutex_;
    bool blocked_ = false;
};
} // namespace metashare::security
