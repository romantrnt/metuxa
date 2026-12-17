package com.metashare.client;

import java.io.IOException;
import javax.net.ssl.SSLHandshakeException;

/** Fixed local diagnostics: no server data, identity, pin or address. */
final class ConnectionFailure extends IOException {
    private static final long serialVersionUID = 1L;

    enum Stage {
        ROUTE("M01", "This connection path is unavailable. Check the cable or private VPN, then try again."),
        REACH_PC("M02", "Cannot reach the PC. Start sharing and check that both devices use the same connection."),
        TEMPORARY_TLS("M03", "Could not start a protected temporary connection. If Remember headsets is on, choose Connect or remember."),
        REMEMBERED_TLS("M04", "Could not start a protected remembered connection. Check the selected PC, Remember headsets, and the date and time on both devices."),
        TEMPORARY_PAIRING("M05", "Temporary pairing did not start. Choose Pair a headset on the PC, or use Connect or remember if Remember headsets is on."),
        REMEMBERED_PAIRING("M06", "Remembered pairing did not start. Turn on Remember headsets, start sharing, then choose Pair a headset on the PC."),
        COMPARE("M07", "Pairing was not confirmed. Compare all ten digits and confirm on both screens."),
        VERIFY_PC("M08", "Could not verify the selected PC. Check that you picked the right device. No pairing was saved."),
        LOCAL_KEY("M09", "This headset could not prepare its remembered connection. Check headset storage and try again."),
        FINISH("M10", "Pairing did not finish. Open a new pairing window on the PC and try again.");

        private final String code, text;
        Stage(String code, String text) { this.code = code; this.text = text; }
        String display() { return text + " (" + code + ")"; }
    }

    private final Stage stage;
    private ConnectionFailure(Stage stage) {
        super(stage.display());
        this.stage = stage;
    }

    static ConnectionFailure at(Throwable error, Stage fallback) {
        if (error instanceof ConnectionFailure) return (ConnectionFailure)error;
        if (error instanceof SSLHandshakeException) {
            // TLS 1.3 can report a rejected client cert on the first pairing
            // read/write after the client-side handshake returns.
            if (fallback == Stage.TEMPORARY_PAIRING) fallback = Stage.TEMPORARY_TLS;
            else if (fallback == Stage.REMEMBERED_PAIRING) fallback = Stage.REMEMBERED_TLS;
        }
        // Do not retain a provider or socket exception with private content.
        return new ConnectionFailure(fallback);
    }

    static String display(Throwable error, Stage fallback) { return at(error, fallback).stage.display(); }
}
