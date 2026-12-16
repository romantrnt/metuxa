package com.metashare.client;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import javax.net.ssl.SSLSocket;

public final class RouteReplay {
    private static String field(String json, String name) {
        var match=Pattern.compile("\""+name+"\":\"?([0-9a-fA-F]+)").matcher(json);
        if (!match.find()) throw new AssertionError("missing field: "+name);
        return match.group(1);
    }
    private static void send(SSLSocket socket, String line) throws Exception {
        socket.getOutputStream().write((line+"\n").getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }
    private static String session(String address, String[] status, int index) throws Exception {
        InetAddress endpoint = InetAddress.getByName(address);
        if (!endpoint.isLoopbackAddress()) throw new AssertionError("non-loopback test");
        try (SSLSocket peer=SecureTransport.pinnedSocket(status[1])) {
            peer.setSoTimeout(3000);
            peer.setEnabledProtocols(new String[]{"TLSv1.3"});
            peer.connect(new InetSocketAddress(endpoint,Integer.parseInt(status[0])),2000);
            peer.startHandshake();
            send(peer,"AUTH "+status[2]);
            var input = new SecureTransport.LineReader(peer.getInputStream());
            String hello = input.readLine();
            if (hello==null || !hello.startsWith("HELLO ") || !"1".equals(field(hello,"feedback")))
                throw new AssertionError("Expected quality HELLO");
            int videoSsrc = Integer.parseUnsignedInt(field(hello,"ssrc"));
            int port = Integer.parseInt(field(hello,"udp_port"));
            LinkedBlockingQueue<Integer> frames=new LinkedBlockingQueue<>();
            RtpReceiver receiver=new RtpReceiver((au,pts,idr)-> {
                if (idr) frames.add(au[au.length-1]&255);
            },null);
            receiver.configure(videoSsrc,Integer.parseInt(field(hello,"pt")),"h264",90000,-1,111,48000);
            receiver.enableExtendedFeedback(true);
            String key = field(hello,"s2c_key");
            receiver.configureSecurity(endpoint,port,
                new SecureTransport.MediaCipher(key,field(hello,"s2c_prefix"),1),
                new SecureTransport.MediaCipher(field(hello,"c2s_key"),field(hello,"c2s_prefix"),2));
            try {
                receiver.start(0);
                send(peer,"READY {\"port\":"+receiver.getLocalPort()+",\"q\":1}");
                if (!"START".equals(input.readLine()) || !"INPUT_STATE false".equals(input.readLine()))
                    throw new AssertionError("Unexpected media startup");
                Integer first=frames.poll(2,TimeUnit.SECONDS);
                if (!Integer.valueOf(index).equals(first)) throw new AssertionError("Stale/missing frame");
                if (index==2) send(peer,"BYE");
                // First session exits without BYE: also test abrupt TLS loss.
                return key;
            } finally { receiver.stop(); }
        }
    }
    private static String[] pair(String address, String port, BufferedReader pipe, Process p)
            throws Exception {
        CompletableFuture<String> comparison = new CompletableFuture<>();
        CompletableFuture<String[]> approved = new CompletableFuture<>();
        PairingClient client = new PairingClient(address,Integer.parseInt(port),new PairingClient.Listener() {
            public void onCode(String value) { comparison.complete(value); }
            public void onPaired(String fingerprint, String token) {
                approved.complete(new String[]{port,fingerprint,token});
            }
            public void onFailure(String message) {
                comparison.completeExceptionally(new AssertionError("Comparison failed"));
                approved.completeExceptionally(new AssertionError("Pairing failed"));
            }
        });
        client.start();
        try {
            String local=comparison.get(5,TimeUnit.SECONDS);
            String request=pipe.readLine();
            if (request==null || !request.contains("\"code\":\""+local+"\"") ||
                !request.contains("\"peer\":\""+address+"\""))
                throw new AssertionError("Incorrect pairing comparison or route");
            client.confirm();
            p.getOutputStream().write((field(request,"id")+"\n").getBytes(StandardCharsets.US_ASCII));
            p.getOutputStream().flush();
            return approved.get(5,TimeUnit.SECONDS);
        } finally { client.cancel(); }
    }
    public static void main(String[] args) throws Exception {
        for(String address : new String[]{"127.0.0.1","::1"}) {
            Process p = new ProcessBuilder(args[0],address).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try (var pipe=new BufferedReader(new InputStreamReader(p.getInputStream(),StandardCharsets.US_ASCII))) {
                String status = pipe.readLine();
                if (status==null) throw new AssertionError("No loopback listener");
                String[] fields=pair(address,status,pipe,p);
                String first=session(address,fields,1);
                String second=session(address,fields,2);
                if (first.equals(second)) throw new AssertionError("keys not rotated");
                if (!p.waitFor(4,TimeUnit.SECONDS) || p.exitValue()!=0)
                    throw new AssertionError("Listener shutdown failed");
                System.out.println("PAIR1 -> pinned TLS 1.3 -> encrypted RTP -> synthetic Annex B, abrupt drop and rekey: "+address);
            } finally { p.destroyForcibly(); }
        }
    }
}
