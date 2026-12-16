package com.metashare.client;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Network;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import java.util.List;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.io.IOException;

/** USB is a separate path. Never offer Wi-Fi addresses from the launcher,
 * never route by the Linux scope, and never claim that ADB is needed. */
final class UsbCableDialog {
    private final Activity owner;
    private final TrustedDevicesDialog chooser;
    private final TrustedDevicesDialog.Status status;
    private AlertDialog dialog;
    private UsbNetwork link;
    private boolean awaitingConsent;

    UsbCableDialog(Activity owner, TrustedDevicesDialog chooser, TrustedDevicesDialog.Status status) {
        this.owner = owner; this.chooser = chooser; this.status = status;
    }
    void open() {
        cancel();
        if (ConnectionCoordinator.INSTANCE.current() != null) {
            status.set("Choose Disconnect all before switching to a USB cable.", true);
            return;
        }
        UsbNetwork requested = new UsbNetwork(owner);
        link = requested; awaitingConsent = true;
        dialog = new AlertDialog.Builder(owner).setTitle("USB cable")
                .setMessage("Plug in a data cable and allow the system USB network request. This can pause other USB sharing.")
                .setNegativeButton("Cancel", (d,w) -> cancel()).create();
        dialog.setOnCancelListener(d -> cancel()); dialog.show();
        requested.request(new UsbNetwork.Result() {
            @Override public void failed(String reason) {
                if (link == requested) { cancel(); status.set(reason, true); }
            }
            @Override public void ready(Network network, int linkKbps) {
                if (link != requested) return;
                awaitingConsent = false;
                if (owner.isFinishing() || owner.isDestroyed()) { cancel(); return; }
                requested.watch(() -> {
                    if (link == requested) { cancel(); status.set("USB disconnected. Reattach the cable and try again.", true); }
                });
                choose(network, linkKbps);
            }
        });
    }
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private Search activeSearch;

    private void choose(Network network, int rate) {
        dialog.dismiss();
        LinearLayout page = QuestUi.column(owner);
        ScrollView scroll = new ScrollView(owner); scroll.addView(page);
        int pad = QuestUi.dp(owner, 16);
        page.setPadding(pad, 0, pad, pad);
        LinearLayout peers = QuestUi.column(owner); page.addView(peers);
        QuestUi.space(page, 10);
        TextView message = QuestUi.text(owner, "", 14, QuestUi.color(owner, R.color.quest_muted));
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(message);
        QuestUi.space(page, 10);
        page.addView(QuestUi.text(owner, "On the PC, start sharing over USB. For a new headset, choose Pair a headset.",
                15, QuestUi.color(owner, R.color.quest_text)));
        QuestUi.space(page, 10);
        Button retry = QuestUi.button(owner, "Search again", false);
        page.addView(retry, new LinearLayout.LayoutParams(-1, -2));
        retry.setOnClickListener(v -> search(network, peers, message, retry));
        QuestUi.space(page, 8);
        LinearLayout entry = QuestUi.disclosure(page, "USB address (optional)");
        EditText address = new EditText(owner); address.setHint("PC address: fe80::…");
        address.setSingleLine(); address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setMinHeight(QuestUi.dp(owner, 52)); entry.addView(address);
        EditText port = new EditText(owner); port.setHint("Base port"); port.setText("7878");
        port.setInputType(InputType.TYPE_CLASS_NUMBER); port.setMinHeight(QuestUi.dp(owner, 52));
        entry.addView(port);
        Button manual = QuestUi.button(owner, "Use this USB address", false);
        entry.addView(manual, new LinearLayout.LayoutParams(-1, -2));
        manual.setOnClickListener(v -> {
            if (link == null) return;
            try {
                HostEndpoint target = HostEndpoint.parse(address.getText().toString(), port.getText().toString());
                UsbEndpoint.scoped(target.host, link.interfaceIndex());
                transfer(target);
            } catch (IOException | IllegalArgumentException invalid) {
                address.setError("Enter a link-local fe80:: address without the % interface, and a valid port.");
            }
        });
        if (rate >= 1000) entry.addView(QuestUi.text(owner, "Reported USB link: " + rate / 1000 + " Mbps",
                13, QuestUi.color(owner, R.color.quest_muted)));
        AlertDialog.Builder builder = new AlertDialog.Builder(owner).setView(scroll);
        if (owner.getResources().getConfiguration().screenHeightDp >= 300) builder.setTitle("USB cable connected");
        dialog = builder.setNegativeButton("Cancel", (d,w) -> cancel()).create();
        dialog.setOnCancelListener(d -> cancel()); dialog.show();
        search(network, peers, message, retry);
    }

    private void search(Network network, LinearLayout peers, TextView message, Button retry) {
        if (activeSearch != null) activeSearch.close();
        if (link == null) return;
        activeSearch = new Search(peers, message, retry);
        activeSearch.start(network, link);
    }
    private final class Search {
        final LinearLayout peers;
        final TextView message;
        final Button retry;
        final UsbOffers offers = new UsbOffers();
        final long started = SystemClock.elapsedRealtime();
        List<HostEndpoint> visible;
        UsbDiscovery mdns;
        UsbBeacon beacon;
        boolean beaconFailed;
        boolean mdnsFailed = Build.VERSION.SDK_INT < 34;
        final Runnable tick = new Runnable() {
            @Override public void run() {
                if (activeSearch != Search.this) return;
                if (SystemClock.elapsedRealtime() - started >= 90_000) {
                    close(); peers.removeAllViews();
                    message.setText("Search ended. Check that the PC is sharing over USB, then search again.");
                    retry.setVisibility(View.VISIBLE);
                    return;
                }
                update(); ui.postDelayed(this, 500);
            }
        };

        Search(LinearLayout peers, TextView message, Button retry) {
            this.peers = peers; this.message = message; this.retry = retry;
        }
        void start(Network network, UsbNetwork route) {
            beacon = new UsbBeacon(route, endpoint -> {
                if (activeSearch != this) return;
                offers.seen(endpoint, SystemClock.elapsedRealtime()); update();
            }, () -> { if (activeSearch == this) { beaconFailed = true; update(); } });
            beacon.start();
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    mdns = new UsbDiscovery(owner, network, route.interfaceIndex(), new UsbDiscovery.Result() {
                        @Override public void changed(String key, HostEndpoint endpoint) {
                            if (activeSearch != Search.this) return;
                            offers.update(key, endpoint); update();
                        }
                        @Override public void unavailable() {
                            if (activeSearch != Search.this) return;
                            mdnsFailed = true; offers.clearMdns(); update();
                        }
                    });
                    mdns.start();
                } catch (IOException unavailable) { mdnsFailed = true; }
            }
            tick.run();
        }
        void update() {
            long now = SystemClock.elapsedRealtime();
            List<HostEndpoint> next = offers.visible(now);
            boolean failed = beaconFailed && mdnsFailed;
            boolean waiting = now - started > 5000;
            String hint = !next.isEmpty() ? "Check the code on both devices when pairing." :
                    failed ? "USB search unavailable. Check USB access and try again." :
                    waiting ? "Still looking. Check that Local discovery is on in metuxa on the PC." :
                    "Looking for a PC on this cable…";
            if (!hint.contentEquals(message.getText())) message.setText(hint);
            retry.setVisibility(next.isEmpty() && (waiting || failed) ? View.VISIBLE : View.GONE);
            if (next.equals(visible)) return;  // Repeated offers must not steal focus.
            visible = next; peers.removeAllViews();
            for (HostEndpoint endpoint : next) {
                QuestUi.space(peers, 8);
                String label = next.size() == 1 ? "Connect to USB PC" : "Connect to " + endpoint.key();
                Button pc = QuestUi.button(owner, label, true);
                peers.addView(pc, new LinearLayout.LayoutParams(-1, -2));
                pc.setOnClickListener(v -> {
                    if (activeSearch == this && offers.visible(SystemClock.elapsedRealtime()).contains(endpoint))
                        transfer(endpoint);
                });
            }
        }
        void close() {
            if (activeSearch == this) activeSearch = null;
            ui.removeCallbacks(tick);
            if (beacon != null) beacon.close();
            if (Build.VERSION.SDK_INT >= 34 && mdns != null) mdns.close();
        }
    }
    private void transfer(HostEndpoint endpoint) {
        if (link == null) return;
        UsbNetwork selected = link; link = null;
        cancel();
        chooser.open(endpoint, selected);
    }
    void stopped() {
        // System consent can briefly cover the launcher. Android releases a
        // pending request automatically after 30 seconds in the background.
        if (!awaitingConsent) cancel();
    }
    void cancel() {
        awaitingConsent = false;
        if (activeSearch != null) activeSearch.close();
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        if (link != null) { link.close(); link = null; }
    }
}
