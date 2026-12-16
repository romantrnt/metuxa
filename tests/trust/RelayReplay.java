package com.metashare.client;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.regex.Pattern;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLException;
import static com.metashare.client.TrustReplay.*;

/**
 * Three explicit loopback addresses stand in for a client, relay and PC.
 * This is an opaque transport test, not a relay daemon, a VPN or a WAN
 * measurement. No production keys, system interfaces or firewall edits.
 */
public final class RelayReplay {
    private static InetSocketAddress loop(int suffix, int port) throws IOException {
        if (suffix < 1 || suffix > 3) throw new AssertionError();
        return new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,(byte)suffix}),port);
    }
    private static Thread pump(Socket from, Socket to) {
        Thread t = new Thread(() -> {
            try {
                from.getInputStream().transferTo(to.getOutputStream());
                to.shutdownOutput();
            } catch (IOException closed) {
                try { to.close(); } catch (IOException ignored) { /* teardown */ }
            }
        }, "opaque-forward");
        t.setDaemon(true);
        t.start();
        return t;
    }
    private static byte[] read(DatagramSocket socket) throws IOException {
        byte[] wire = new byte[1600];
        DatagramPacket datagram = new DatagramPacket(wire,wire.length);
        socket.receive(datagram);
        if (datagram.getLength() <= 32 || datagram.getLength() >= wire.length ||
                wire[0]!='M' || wire[1]!='X' || wire[2]!='G' || wire[3]!='1')
            throw new AssertionError("Unexpected relay envelope");
        return Arrays.copyOf(wire,datagram.getLength());
    }
    private static void send(DatagramSocket socket, byte[] wire) throws IOException {
        socket.send(new DatagramPacket(wire,wire.length,socket.getRemoteSocketAddress()));
    }
    private static void send(SSLSocket socket, String message) throws IOException {
        socket.getOutputStream().write((message+"\n").getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }
    private static void media(Host host, SSLSocket client) throws Exception {
        client.startHandshake();
        check("TLSv1.3".equals(client.getSession().getProtocol()));
        send(client,"TRUST2");
        var lines = new SecureTransport.LineReader(client.getInputStream());
        String hello = lines.readLine();
        check(hello != null && hello.startsWith("HELLO "));
        var match = Pattern.compile("\"udp_port\":([0-9]+)").matcher(hello);
        check(match.find());
        int port = Integer.parseInt(match.group(1));
        try (DatagramSocket receiver = new DatagramSocket(loop(1,0));
             DatagramSocket edge = new DatagramSocket(loop(2,port));
             DatagramSocket origin = new DatagramSocket(loop(3,receiver.getLocalPort()));
             var inbound = new SecureTransport.MediaCipher(field(hello,"s2c_key"),field(hello,"s2c_prefix"),1);
             var outbound = new SecureTransport.MediaCipher(field(hello,"c2s_key"),field(hello,"c2s_prefix"),2)) {
            // The intermediary only sees encrypted datagrams. Neither TLS
            // termination nor editing HELLO or READY is needed here.
            receiver.connect(loop(2,port));
            edge.connect(loop(1,receiver.getLocalPort()));
            origin.connect(loop(1,port));
            for (DatagramSocket s : new DatagramSocket[]{receiver,edge,origin}) s.setSoTimeout(2000);
            send(client,"READY {\"port\":"+receiver.getLocalPort()+",\"q\":1}");
            check("START".equals(lines.readLine()) && "INPUT_STATE false".equals(lines.readLine()));
            host.send("FRAME");
            byte[] frame = null;
            for (int i=0; i<5; ++i) {
                byte[] wire = read(origin);
                byte[] bad = wire.clone();
                bad[bad.length-1] ^= 1;
                send(edge,bad);
                byte[] corrupt = read(receiver);
                check(inbound.open(corrupt,0,corrupt.length) == null);
                send(edge,wire);
                byte[] valid = read(receiver);
                byte[] plain = inbound.open(valid,0,valid.length);
                check(plain != null && plain.length >= 12);
                send(edge,wire);
                byte[] replay = read(receiver);
                check(inbound.open(replay,0,replay.length) == null);
                if ((plain[1]&0x7f) == 96) { frame = plain; break; }
            }
            check(frame != null && Arrays.equals(Arrays.copyOfRange(frame,12,frame.length),
                    new byte[]{0x65,0x29,0x31,(byte)0x8b,0x23,0x64}));
            // Send a real encrypted picture-loss indication in reverse,
            // using the authenticated media source identifier.
            byte[] pli = ByteBuffer.allocate(12).putInt(0x81ce0002).putInt(1).put(frame,8,4).array();
            send(receiver,outbound.seal(pli));
            send(origin,read(edge));
            host.send("AWAIT_PLI");
            check("2".equals(host.status.readLine()));
            host.send("REVOKE");
            check("REMOVED".equals(host.status.readLine()));
            try { check(lines.readLine() == null); }
            catch (SocketException | SSLException closed) { ++checks; }
        }
    }
    public static void main(String[] args) throws Exception {
        binary = args[0];
        Path root = Path.of(args[1]);
        TrustedChannel.Identity a = identity(root.resolve("a.p12"));
        try (Host host = new Host(root.resolve("relay-test"),true,"127.0.0.1");
             ServerSocket server = new ServerSocket()) {
            String identity = host.enroll(a,true,true);
            check(identity.equals(host.pin));
            server.bind(loop(2,0));
            server.setSoTimeout(2500);
            try (SSLSocket client = TrustedChannel.authenticatedSocket(a,identity);
                 Socket upstream = new Socket()) {
                client.setSoTimeout(4000);
                client.bind(loop(1,0));
                client.connect(loop(2,server.getLocalPort()),2000);
                upstream.bind(loop(3,0));
                upstream.connect(host.addr,2000);
                try (Socket accepted = server.accept()) {
                    accepted.setSoTimeout(5000);
                    upstream.setSoTimeout(5000);
                    Thread forward = pump(accepted,upstream);
                    Thread reverse = pump(upstream,accepted);
                    media(host,client);
                    client.shutdownOutput();
                    forward.join(2000); reverse.join(2000);
                    check(!forward.isAlive() && !reverse.isAlive());
                }
            }
            host.count(0);
            host.unauthorized(a,"TRUST2");
        }
        System.out.println("Opaque loopback relay: mutual TLS, MXG1 frame, RTCP, tamper/replay, revocation OK ("+checks+")");
    }
}
