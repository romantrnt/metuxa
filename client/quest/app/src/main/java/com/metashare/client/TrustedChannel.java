package com.metashare.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/** Negotiated only by the explicit Remember both devices flow. Never exchange
 * the server's ephemeral AUTH token for a persistent trust relationship. */
final class TrustedChannel {
    private TrustedChannel() {}

    /** A private handle; Android keys are non-exportable and unique per host. */
    static final class Identity extends X509ExtendedKeyManager {
        private final PrivateKey handle;
        private final X509Certificate cert;
        private static final String LOCAL="local";
        Identity(PrivateKey key, X509Certificate cert) throws GeneralSecurityException {
            checkLeaf(cert);
            if(key==null || !"EC".equalsIgnoreCase(key.getAlgorithm())) throw new GeneralSecurityException("Pair again");
            this.handle=key;
            this.cert=cert;
        }
        String pin() throws GeneralSecurityException { return PairingCode.hex(sha(cert.getPublicKey().getEncoded())); }
        @Override public String[] getClientAliases(String type,Principal[] issuers) {
            return "EC".equalsIgnoreCase(type)?new String[]{LOCAL}:null;
        }
        @Override public String chooseClientAlias(String[] types,Principal[] issuers,Socket socket) {
            if(types!=null) for(String type:types) if(getClientAliases(type,issuers)!=null) return LOCAL;
            return null;
        }
        @Override public String[] getServerAliases(String type,Principal[] issuers) { return null; }
        @Override public String chooseServerAlias(String type,Principal[] issuers,Socket socket) { return null; }
        @Override public X509Certificate[] getCertificateChain(String alias) {
            return LOCAL.equals(alias)?new X509Certificate[]{cert}:null;
        }
        @Override public PrivateKey getPrivateKey(String alias) { return LOCAL.equals(alias)?handle:null; }
    }

    interface Confirmation {
        default void checkHost(String pin) throws IOException {}
        // Called on a worker, while the comparison is also visible at the PC.
        void show(String digits) throws IOException;
        // Must require positive, local approval. Implementations enforce the
        // deadline on UI futures and abort on cancellation/activity closure.
        boolean await(long remainingMillis) throws IOException;
    }
    interface SocketBinding { void bind(Socket candidate) throws IOException; }
    private static byte[] sha(byte[] bytes) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }
    private static void checkLeaf(X509Certificate leaf) throws GeneralSecurityException {
        if(leaf==null || !(leaf.getPublicKey() instanceof ECPublicKey) ||
                ((ECPublicKey)leaf.getPublicKey()).getParams().getCurve().getField().getFieldSize()!=256)
            throw new CertificateException("Expected a local EC identity");
        leaf.checkValidity();
        leaf.verify(leaf.getPublicKey());
    }
    private static SSLSocket socket(Identity client, byte[] expected) throws GeneralSecurityException,IOException {
        if(client==null) throw new GeneralSecurityException("Pair again");
        X509TrustManager trust = new X509TrustManager() {
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            @Override public void checkClientTrusted(X509Certificate[] chain,String type) throws CertificateException {
                throw new CertificateException("Unexpected identity role");
            }
            @Override public void checkServerTrusted(X509Certificate[] chain,String type) throws CertificateException {
                if(chain==null || chain.length!=1) throw new CertificateException("Expected exactly one host identity");
                try {
                    checkLeaf(chain[0]);
                    if(expected!=null && !MessageDigest.isEqual(expected,sha(chain[0].getPublicKey().getEncoded())))
                        throw new CertificateException("PC key changed. Pair again.");
                } catch(GeneralSecurityException e) { throw new CertificateException("PC identity rejected",e); }
            }
        };
        // A fresh context also prevents a cached ticket from bypassing new proof.
        SSLContext context=SSLContext.getInstance("TLS");
        context.init(new KeyManager[]{client},new TrustManager[]{trust},null);
        SSLSocket result=(SSLSocket)context.getSocketFactory().createSocket();
        result.setEnabledProtocols(new String[]{"TLSv1.3"});
        return result;
    }
    static SSLSocket authenticatedSocket(Identity identity,String hostPin) throws GeneralSecurityException,IOException {
        if(hostPin==null || !hostPin.matches("[a-f0-9]{64}")) throw new GeneralSecurityException("Pair again");
        return socket(identity,SecureTransport.unhex(hostPin,32));
    }
    private static void send(SSLSocket peer,String line) throws IOException {
        peer.getOutputStream().write((line+"\n").getBytes(StandardCharsets.US_ASCII));
        peer.getOutputStream().flush();
    }
    private static String read(SecureTransport.LineReader input,long deadline) throws IOException {
        while(deadline-System.nanoTime()>0) {
            try {
                String line=input.readLine();
                if(line==null) throw new IOException("Pairing interrupted");
                return line;
            } catch(SocketTimeoutException ignored) { /* Absolute deadline remains fixed. */ }
        }
        throw new IOException("Pairing expired");
    }
    static String enroll(Identity newClient,InetSocketAddress endpoint,SocketBinding binding,Confirmation approval)
            throws IOException,GeneralSecurityException {
        if(approval==null || endpoint==null || endpoint.isUnresolved())
            throw ConnectionFailure.at(null, ConnectionFailure.Stage.REACH_PC);
        byte[] random=new byte[32];
        ConnectionFailure.Stage phase=ConnectionFailure.Stage.LOCAL_KEY;
        long deadline=System.nanoTime()+60_000_000_000L;
        // Unpinned channel is quarantined: no stream, metadata, input or reusable secret.
        try(SSLSocket peer=socket(newClient,null)) {
            phase=ConnectionFailure.Stage.ROUTE;
            if(binding!=null) binding.bind(peer);
            phase=ConnectionFailure.Stage.REACH_PC;
            peer.setSoTimeout(5000);
            peer.setTcpNoDelay(true);
            peer.connect(endpoint,3000);
            phase=ConnectionFailure.Stage.REMEMBERED_TLS;
            peer.startHandshake();
            peer.setSoTimeout(500);
            X509Certificate leaf=(X509Certificate)peer.getSession().getPeerCertificates()[0];
            String hostPin=PairingCode.hex(sha(leaf.getPublicKey().getEncoded()));
            phase=ConnectionFailure.Stage.VERIFY_PC;
            approval.checkHost(hostPin);
            phase=ConnectionFailure.Stage.LOCAL_KEY;
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            hash.update("metuxa-pair2-mutual-tls\0".getBytes(StandardCharsets.US_ASCII));
            hash.update(sha(leaf.getEncoded()));
            hash.update(SecureTransport.unhex(newClient.pin(),32));
            String transcript=PairingCode.hex(hash.digest());
            new SecureRandom().nextBytes(random);
            String nonce=PairingCode.hex(random);
            SecureTransport.LineReader input=new SecureTransport.LineReader(peer.getInputStream());
            phase=ConnectionFailure.Stage.REMEMBERED_PAIRING;
            send(peer,"PAIR2 "+PairingCode.commitment(transcript,nonce));
            String[] challenge=read(input,deadline).split(" ",-1);
            if(challenge.length!=3 || !"PAIR_CHALLENGE2".equals(challenge[0]) ||
                    !challenge[1].matches("[0-9a-f]{32}") || !challenge[2].matches("[0-9a-f]{64}"))
                throw new IOException("Remembering is not enabled on this PC");
            String digits=PairingCode.comparison(transcript,nonce,challenge[2],challenge[1]);
            send(peer,"PAIR_REVEAL2 "+nonce);
            if(!"PAIR_WAIT2".equals(read(input,deadline))) throw new IOException("PC refused pairing");
            phase=ConnectionFailure.Stage.COMPARE;
            approval.show(digits);
            if(!"PAIR_READY2".equals(read(input,deadline))) throw new IOException("PC did not confirm pairing");
            long remaining=(deadline-System.nanoTime())/1_000_000L;
            if(remaining<=0 || !approval.await(remaining) || deadline-System.nanoTime()<=0)
                throw new IOException("Pairing not confirmed");
            phase=ConnectionFailure.Stage.FINISH;
            send(peer,"PAIR_CONFIRM2");
            if(!"PAIRED2".equals(read(input,deadline))) throw new IOException("PC did not remember the headset");
            return hostPin;
        } catch (Exception failure) {
            throw ConnectionFailure.at(failure, phase);
        } finally { Arrays.fill(random,(byte)0); }
    }
}
