package com.metashare.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.util.HashSet;
import javax.net.ssl.SSLHandshakeException;

final class ConnectionFailureTests {
    private static int checks;
    private static void require(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }
    public static void main(String[] args) throws Exception {
        String privateText = "fe80::dead:beef 10.999.41.9 private-host test-transcript";
        IOException generic = new IOException(privateText);
        var ids = new HashSet<String>();
        for (ConnectionFailure.Stage phase : ConnectionFailure.Stage.values()) {
            ConnectionFailure f = ConnectionFailure.at(generic, phase);
            String display = ConnectionFailure.display(f, ConnectionFailure.Stage.FINISH);
            require(display.equals(phase.display()), "unexpected local text for "+phase);
            require(display.contains("(M") && ids.add(display.substring(display.lastIndexOf("(M"))), "diagnostic ID unique");
            require(!display.contains("private-host") && !display.contains("fe80::") && f.getCause()==null, "discard provider data");
            require(ConnectionFailure.at(f,ConnectionFailure.Stage.ROUTE)==f, "retain original stage");
        }
        require(ConnectionFailure.display(new SSLHandshakeException(privateText), ConnectionFailure.Stage.TEMPORARY_PAIRING)
                .equals(ConnectionFailure.Stage.TEMPORARY_TLS.display()), "late TLS temporary alert");
        require(ConnectionFailure.display(new SSLHandshakeException(privateText), ConnectionFailure.Stage.REMEMBERED_PAIRING)
                .equals(ConnectionFailure.Stage.REMEMBERED_TLS.display()), "late TLS remembered alert");
        require(ConnectionFailure.display(new SocketTimeoutException(privateText), ConnectionFailure.Stage.COMPARE)
                .equals(ConnectionFailure.Stage.COMPARE.display()), "timeout after showing code remains comparison");
        try {
            TrustedChannel.enroll(null, InetSocketAddress.createUnresolved("private-host",7878), null, null);
            throw new AssertionError("unresolved address bypass");
        } catch (ConnectionFailure failed) {
            require(failed.getMessage().equals(ConnectionFailure.Stage.REACH_PC.display()), "unresolved endpoint no socket");
        }
        System.out.println("Safe connection diagnostics checks: " + checks);
    }
}
