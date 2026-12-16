package com.metashare.client;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** One pair dialog, one comparison and no reusable code. Legacy token profiles
 * never appear here. An address is a dial hint, not evidence of PC identity. */
final class TrustedDevicesDialog {
    interface Connect { void start(HostEndpoint endpoint, RememberedPeer peer); }
    interface Status { void set(String message, boolean error); }
    private final Activity owner;
    private final Context app;
    private final Connect connect;
    private final Status status;
    private final Runnable disconnect;
    private long generation;
    private AlertDialog dialog;
    private Attempt attempt;
    private PeerRoute route = PeerRoute.LAN;
    private PeerRoute takeRoute() {
        PeerRoute selected = route;
        route = PeerRoute.LAN;
        return selected;
    }

    TrustedDevicesDialog(Activity owner, Connect connect, Status status, Runnable disconnect) {
        this.owner = owner;
        this.app = owner.getApplicationContext();
        this.connect = connect;
        this.status = status;
        this.disconnect = disconnect;
    }
    static String label(String pin) { return "PC  " + pin.substring(0,4) + " " + pin.substring(4,8); }
    private static SharedPreferences hints(Context app) {
        return app.getSharedPreferences("metuxa_route_hints", Context.MODE_PRIVATE);
    }
    static void rememberAddress(Context app, String pin, HostEndpoint endpoint, PeerRoute via) {
        String key = via.hintKey(pin);
        if (key != null) hints(app).edit().putString(key, endpoint.host).putInt(key + ".port", endpoint.port).apply();
    }
    private HostEndpoint lastAddress(String pin) {
        try {
            SharedPreferences entries = hints(app);
            String key = route.hintKey(pin);
            if (key == null) return null;
            HostEndpoint saved = new HostEndpoint(entries.getString(key, ""), entries.getInt(key + ".port", 0));
            if (route instanceof PrivateTunnel) TunnelEndpoint.parse(saved.host);
            return saved;
        } catch (ClassCastException | IllegalArgumentException | IOException e) { return null; }
    }
    private static void worker(Runnable action) {
        Thread t = new Thread(action, "MetuxaTrustedDevice");
        t.setDaemon(true); t.start();
    }
    private boolean active(long turn) {
        return turn == generation && !owner.isFinishing() && !owner.isDestroyed();
    }
    void cancel() {
        generation++;
        takeRoute().close();
        if (attempt != null) { attempt.abort(); attempt = null; }
        if (dialog != null) { dialog.dismiss(); dialog = null; }
    }
    private void present(AlertDialog next) {
        if (dialog != null) dialog.dismiss();
        dialog = next;
        next.setOnCancelListener(d -> { if (dialog == next) cancel(); });
        next.show();
    }
    void open(HostEndpoint current) { open(current, PeerRoute.LAN); }
    void open(HostEndpoint current, PeerRoute selected) { open(current, selected, false); }
    void open(HostEndpoint current, PeerRoute selected, boolean offerNewPairing) {
        cancel();
        route = selected;
        final long turn = generation;
        selected.watch(() -> error(turn, "Connection path lost. Reconnect and try again."));
        present(new AlertDialog.Builder(owner).setTitle("Remembered PCs").setMessage("Checking this headset…")
                .setNegativeButton("Cancel", (d,w) -> cancel()).create());
        worker(() -> {
            try {
                List<String> devices = AndroidPeerKeys.hosts(app);
                owner.runOnUiThread(() -> { if (active(turn)) list(devices, current, offerNewPairing); });
            } catch (Exception e) { error(turn, "Could not read headset storage."); }
        });
    }
    private void error(long turn, String message) {
        owner.runOnUiThread(() -> {
            if (active(turn)) { cancel(); status.set(message, true); }
        });
    }
    private void list(List<String> devices, HostEndpoint current, boolean offerNewPairing) {
        boolean vpn = route instanceof PrivateTunnel;
        boolean usb = route instanceof UsbNetwork;
        if (current != null) {
            // Only a previously saved, unambiguous address can select a pin.
            // The TLS verifier still checks that exact pin before use. A USB
            // scope never persists, so USB asks which identity to verify.
            String matching = null;
            for (String pin : devices) {
                if (!current.equals(lastAddress(pin))) continue;
                if (matching != null) { matching = null; break; }
                matching = pin;
            }
            // During a new pairing window the same IP may now belong to
            // another PC. Keep the saved key and let the user choose; never
            // auto-enroll or fall back after a pin mismatch.
            if (matching != null && !offerNewPairing) { choose(current, matching); return; }
            if (devices.isEmpty()) { choose(current, null); return; }
        }

        ScrollView scroll = new ScrollView(owner);
        LinearLayout page = QuestUi.column(owner); scroll.addView(page);
        boolean compact = owner.getResources().getConfiguration().screenHeightDp < 300;
        int p = QuestUi.dp(owner, compact ? 12 : 20);
        page.setPadding(p, compact ? 0 : p, p, p);
        String guidance;
        if (current != null) guidance = compact ? "Match the PC ID." :
                "Choose the PC ID shown in metuxa, or pair a new PC.";
        else if (devices.isEmpty()) guidance = vpn ? "No PCs yet. Return to Private VPN and enter the PC's VPN address." :
                "No PCs yet. Turn on Remember headsets on your PC and choose a connection on this headset.";
        else guidance = vpn ? "Only saved VPN addresses are used here." : "Choose a PC to connect on the local network.";
        page.addView(QuestUi.text(owner, guidance, 14, QuestUi.color(owner, R.color.quest_muted)));
        for (String pin : devices) {
            QuestUi.space(page, 12);
            if (current != null) {
                Button use = QuestUi.button(owner, "Connect to " + label(pin), false);
                page.addView(use, new LinearLayout.LayoutParams(-1, -2));
                use.setOnClickListener(v -> choose(current, pin));
                continue;
            }
            HostEndpoint last = lastAddress(pin);
            QuestUi.heading(page, label(pin));
            if (last != null) {
                Button use = QuestUi.button(owner, "Connect to " + last.key(), true);
                page.addView(use, new LinearLayout.LayoutParams(-1, -2));
                use.setOnClickListener(v -> choose(last, pin));
            } else page.addView(QuestUi.text(owner, vpn ?
                    "No VPN address saved. Enter one on the Private VPN screen." :
                    "No local address saved. Choose Local network or USB cable to find this PC.",
                    14, QuestUi.color(owner, R.color.quest_muted)));
            QuestUi.space(page, 8);
            Button forget = QuestUi.button(owner, "Forget " + label(pin), false);
            page.addView(forget, new LinearLayout.LayoutParams(-1, -2));
            forget.setOnClickListener(v -> forget(pin));
        }
        if (current != null) {
            QuestUi.divider(page);
            Button pair = QuestUi.button(owner, "Pair a new PC", false);
            page.addView(pair, new LinearLayout.LayoutParams(-1, -2));
            QuestUi.space(page, 6);
            page.addView(QuestUi.text(owner, "Choose Pair a headset on the PC first.",
                    14, QuestUi.color(owner, R.color.quest_muted)));
            pair.setOnClickListener(v -> choose(current, null));
        }
        String title = current == null ? (vpn ? "Remembered VPN PCs" : "Remembered PCs") :
                (usb ? "Connect via USB" : vpn ? "Connect via VPN" : "Connect to " + current.key());
        AlertDialog.Builder builder = new AlertDialog.Builder(owner).setView(scroll);
        if (!compact || current == null) builder.setTitle(title);
        present(builder.setNegativeButton("Cancel", (d,w) -> cancel()).create());
    }
    private void choose(HostEndpoint endpoint, String pin) {
        Runnable run = () -> {
            if (dialog != null) { dialog.dismiss(); dialog = null; }
            if (ConnectionCoordinator.INSTANCE.current() != null) disconnect.run();
            if (pin == null) enroll(endpoint);
            else {
                PeerRoute selected = takeRoute(); cancel();
                connect.start(endpoint, new RememberedPeer(app, pin, selected));
            }
        };
        if (ConnectionCoordinator.INSTANCE.current() == null) { run.run(); return; }
        present(new AlertDialog.Builder(owner).setTitle("Replace the current connection?")
                .setMessage("All screens will disconnect before contacting " + endpoint.key() + ".")
                .setPositiveButton("Continue", (d,w) -> run.run()).setNegativeButton("Cancel", (d,w) -> cancel()).create());
    }
    private void forget(String pin) {
        present(new AlertDialog.Builder(owner).setTitle("Forget " + label(pin) + "?")
                .setMessage("Closes this PC's screens and deletes its headset key. Pair again to reconnect. You can also remove this headset on your PC.")
                .setNegativeButton("Cancel", (d,w) -> cancel())
                .setPositiveButton("Forget", (d,w) -> {
                    cancel();
                    final long turn = generation;
                    ConnectionCoordinator.Connection live = ConnectionCoordinator.INSTANCE.current();
                    if (live != null && live.remembered != null && pin.equals(live.pin)) disconnect.run();
                    worker(() -> {
                        try {
                            AndroidPeerKeys.forget(app, pin);
                            hints(app).edit().remove(pin).remove(pin + ".port")
                                    .remove(pin + ".vpn").remove(pin + ".vpn.port").apply();
                            owner.runOnUiThread(() -> { if (active(turn)) status.set("PC forgotten on this headset.", false); });
                        } catch (Exception e) { error(turn, "Could not remove the headset key. Revoke access on the PC."); }
                    });
                }).create());
    }
    private void enroll(HostEndpoint endpoint) {
        Attempt next = new Attempt(endpoint, generation);
        attempt = next;
        present(new AlertDialog.Builder(owner).setTitle("Pair and remember")
                .setMessage("Connecting… Choose Pair a headset on the PC.")
                .setNegativeButton("Cancel", (d,w) -> cancel()).setPositiveButton("Codes match", null).create());
        Button yes = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        yes.setEnabled(false);
        yes.setOnClickListener(v -> {
            if (attempt != next || !active(next.turn)) return;
            next.approved.complete(true); yes.setEnabled(false);
            dialog.setMessage("Confirmed here. Waiting for the PC…");
        });
        worker(next::run);
    }
    private final class Attempt implements TrustedChannel.Confirmation {
        final HostEndpoint endpoint;
        final PeerRoute selected = route;
        final long turn;
        final CompletableFuture<Boolean> approved = new CompletableFuture<>();
        volatile boolean stopped, alreadyKnown;
        volatile SocketShutdown socket;

        Attempt(HostEndpoint endpoint, long turn) { this.endpoint = endpoint; this.turn = turn; }
        void abort() {
            stopped = true; approved.complete(false);
            SocketShutdown active = socket;
            if (active != null) active.request();
        }
        @Override public void checkHost(String pin) throws IOException {
            if (AndroidPeerKeys.contains(app, pin)) {
                alreadyKnown = true; throw new IOException("Already paired");
            }
        }
        @Override public void show(String digits) {
            owner.runOnUiThread(() -> {
                if (attempt != this || !active(turn) || stopped) return;
                dialog.setMessage(QuestUi.comparison(digits));
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
            });
        }
        @Override public boolean await(long millis) throws IOException {
            try { return approved.get(millis, TimeUnit.MILLISECONDS) && !stopped; }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Pairing cancelled", e); }
            catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                throw new IOException("Pairing expired", e);
            }
        }
        void run() {
            String alias = null;
            ConnectionFailure.Stage phase = ConnectionFailure.Stage.LOCAL_KEY;
            try {
                if (stopped) return;
                alias = AndroidPeerKeys.begin();
                if (stopped) return;
                TrustedChannel.Identity identity = AndroidPeerKeys.byAlias(alias);
                phase = selected == PeerRoute.LAN ? ConnectionFailure.Stage.REACH_PC : ConnectionFailure.Stage.ROUTE;
                InetSocketAddress remote = new InetSocketAddress(selected.resolve(endpoint.host), endpoint.port);
                phase = ConnectionFailure.Stage.REMEMBERED_PAIRING;
                String pin = TrustedChannel.enroll(identity, remote, peer -> {
                    socket = new SocketShutdown(peer, "MetuxaEnrollClose");
                    if (stopped) throw new IOException("Pairing cancelled");
                    selected.bind(peer);
                }, this);
                if (stopped) return;
                phase = ConnectionFailure.Stage.LOCAL_KEY;
                AndroidPeerKeys.commit(app, pin, alias);
                alias = null;
                rememberAddress(app, pin, endpoint, selected);
                owner.runOnUiThread(() -> {
                    if (attempt != this || !active(turn) || stopped) return;
                    attempt = null; PeerRoute transfer = takeRoute(); cancel();
                    connect.start(endpoint, new RememberedPeer(app, pin, transfer));
                });
            } catch (Exception failure) {
                error(turn, alreadyKnown ? "PC already remembered. Choose its current address instead of pairing again." :
                        ConnectionFailure.display(failure, phase));
            } finally {
                if (alias != null) try { AndroidPeerKeys.discard(alias); }
                catch (Exception ignored) { /* A handle without its protected record cannot connect. */ }
            }
        }
    }
}
