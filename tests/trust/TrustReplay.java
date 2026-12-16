package com.metashare.client;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLException;

public final class TrustReplay {
    static int checks;
    static String binary;
    static void check(boolean ok) { ++checks; if(!ok) throw new AssertionError("Check "+checks); }
    static String field(String json,String name) {
        var match=Pattern.compile("\""+name+"\":\"([0-9a-fA-F ]+)\"").matcher(json);
        check(match.find());
        return match.group(1);
    }
    interface Call { void run() throws Exception; }
    static void denied(Call call) throws Exception {
        try { call.run(); } catch(SocketTimeoutException e) { throw new AssertionError("Timeout is not denial",e); }
        catch(IOException | GeneralSecurityException expected) { ++checks; return; }
        throw new AssertionError("Unexpected authorization");
    }
    static TrustedChannel.Identity identity(Path file) throws Exception {
        KeyStore ks=KeyStore.getInstance("PKCS12");
        char[] temporary=System.getenv("TEST_PASSWORD").toCharArray();
        try(var input=Files.newInputStream(file)) { ks.load(input,temporary); }
        return new TrustedChannel.Identity((PrivateKey)ks.getKey("quest",temporary),
            (X509Certificate)ks.getCertificate("quest"));
    }
    static final class Host implements AutoCloseable {
        final Process process;
        final BufferedReader status;
        final String pin,cert;
        final InetSocketAddress addr;
        Host(Path dir,boolean first,String ip) throws Exception {
            InetAddress route=InetAddress.getByName(ip);
            check(route.isLoopbackAddress());
            process=new ProcessBuilder(binary,first?"new":"load",dir.toString(),ip)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            status=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.US_ASCII));
            String[] fields=status.readLine().split(" ");
            addr=new InetSocketAddress(route,Integer.parseInt(fields[0]));
            pin=fields[1]; cert=fields[2];
        }
        void send(String cmd) throws IOException {
            process.getOutputStream().write((cmd+"\n").getBytes(StandardCharsets.US_ASCII));
            process.getOutputStream().flush();
        }
        void count(int value) throws IOException {
            send("COUNT");
            check(Integer.toString(value).equals(status.readLine()));
        }
        String enroll(TrustedChannel.Identity identity,boolean pc,boolean headset) throws Exception {
            return TrustedChannel.enroll(identity,addr,null,new TrustedChannel.Confirmation() {
                public void show(String code) throws IOException {
                    String request=status.readLine();
                    check(code.equals(field(request,"code")));
                    send((pc?"ACCEPT ":"DENY ")+field(request,"id"));
                }
                public boolean await(long ms) {
                    check(ms>0 && ms<=60_000 && pc);
                    return headset;
                }
            });
        }
        SSLSocket session(TrustedChannel.Identity client,String hostPin,String line) throws Exception {
            SSLSocket socket=TrustedChannel.authenticatedSocket(client,hostPin);
            try {
                socket.setSoTimeout(3000);
                socket.connect(addr,3000);
                socket.startHandshake();
                check("TLSv1.3".equals(socket.getSession().getProtocol()));
                socket.getOutputStream().write((line+"\n").getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                return socket;
            } catch(Exception e) { socket.close(); throw e; }
        }
        void unauthorized(TrustedChannel.Identity identity,String line) throws Exception {
            try(SSLSocket peer=session(identity,pin,line)) {
                String answer=new SecureTransport.LineReader(peer.getInputStream()).readLine();
                check("ERROR AUTH".equals(answer));
            }
        }
        String stream(TrustedChannel.Identity identity,String pairedPin,boolean revoke) throws Exception {
            try(SSLSocket peer=session(identity,pairedPin,"TRUST2")) {
                var input=new SecureTransport.LineReader(peer.getInputStream());
                String hello=input.readLine();
                check(hello!=null && hello.startsWith("HELLO "));
                peer.getOutputStream().write("READY {\"port\":8901,\"q\":1}\n".getBytes(StandardCharsets.US_ASCII));
                peer.getOutputStream().flush();
                check("START".equals(input.readLine()) && "INPUT_STATE false".equals(input.readLine()));
                if(revoke) {
                    send("REVOKE");
                    check("REMOVED".equals(status.readLine()));
                    try { check(input.readLine()==null); } catch(SocketException | SSLException closed) { ++checks; }
                }
                return field(hello,"s2c_key");
            }
        }
        @Override public void close() throws IOException {
            try {
                send("STOP");
                check(process.waitFor(4,TimeUnit.SECONDS) && process.exitValue()==0);
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException(ex);
            } finally { process.destroyForcibly(); }
        }
    }
    static void blocked(Path dir) throws Exception {
        Process failed=new ProcessBuilder(binary,"blocked",dir.toString(),"127.0.0.1")
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try { check(failed.waitFor(4,TimeUnit.SECONDS) && failed.exitValue()==0); }
        finally { failed.destroyForcibly(); }
    }
    public static void main(String[] args) throws Exception {
        binary=args[0];
        Path root=Path.of(args[1]), store=root.resolve("host");
        TrustedChannel.Identity a=identity(root.resolve("a.p12")), b=identity(root.resolve("b.p12"));
        check(!a.pin().equals(b.pin()));
        String pin,cert,key;
        try(Host h=new Host(store,true,"127.0.0.1")) {
            h.count(0);
            h.unauthorized(a,"TRUST2");
            h.unauthorized(a,"AUTH "+"0".repeat(32));
            denied(()->h.enroll(a,false,true));
            h.count(0);
        }
        try(Host h=new Host(store,false,"127.0.0.1")) {
            denied(()->h.enroll(a,true,false));
            h.count(0);
        }
        try(Host h=new Host(store,false,"127.0.0.1")) {
            pin=h.enroll(a,true,true);
            cert=h.cert;
            check(pin.equals(h.pin) && !pin.equals(cert));
            h.count(1);
            h.unauthorized(b,"TRUST2");
            h.unauthorized(a,"AUTH "+"0".repeat(32));
            key=h.stream(a,pin,false);
        }
        try(Host h=new Host(store,false,"::1")) {
            check(pin.equals(h.pin) && !cert.equals(h.cert));
            denied(()->h.session(a,"0".repeat(64),"TRUST2").close());
            h.count(1);
            check(!key.equals(h.stream(a,pin,true)));
            h.count(0); h.unauthorized(a,"TRUST2");
        }
        try(Host h=new Host(store,false,"127.0.0.1")) {
            h.count(0); h.unauthorized(a,"TRUST2");
        }
        try(Host h=new Host(root.resolve("other"),true,"127.0.0.1")) {
            check(!h.pin.equals(pin));
            denied(()->h.session(a,pin,"TRUST2").close());
        }
        Path hosts=store.resolve("peers"), identity=store.resolve("identity.p8");
        byte[] original=Files.readAllBytes(hosts);
        Files.setPosixFilePermissions(identity,PosixFilePermissions.fromString("rw-r--r--")); blocked(store);
        Files.setPosixFilePermissions(identity,PosixFilePermissions.fromString("rw-------"));
        Files.writeString(hosts,"v1 profile token\n"); blocked(store);
        Files.write(hosts,original);
        Files.createSymbolicLink(root.resolve("alias"),store); blocked(root.resolve("alias"));
        Files.move(identity,root.resolve("saved")); blocked(store);
        Files.createSymbolicLink(identity,root.resolve("saved")); blocked(store);
        Files.delete(identity); Files.writeString(identity,"invalid");
        Files.setPosixFilePermissions(identity,PosixFilePermissions.fromString("rw-------")); blocked(store);
        System.out.println(checks+" paired trust checks: both confirmations, host restart, IPv4 to IPv6, key change, channel revoke, no AUTH fallback, store loss/corruption.");
    }
}
