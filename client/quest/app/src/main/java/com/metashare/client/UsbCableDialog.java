package com.metashare.client;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Network;
import android.os.Build;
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
    private UsbDiscovery discovery;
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
    private void choose(Network network, int rate) {
        dialog.dismiss();
        LinearLayout page = QuestUi.column(owner);
        ScrollView scroll = new ScrollView(owner); scroll.addView(page);
        int pad = QuestUi.dp(owner, 20); page.setPadding(pad,pad,pad,pad);
        String linkRate = rate > 0 ? "Reported link: " + rate / 1000 + " Mbps. " : "";
        page.addView(QuestUi.text(owner, linkRate + "On the PC, choose USB cable and start sharing. Choose the PC below or enter the IPv6 address shown on the PC.",
                14, QuestUi.color(owner, R.color.quest_muted)));
        LinearLayout peers = QuestUi.column(owner); page.addView(peers);
        QuestUi.space(page, 12);
        EditText address = new EditText(owner); address.setHint("PC address: fe80::…");
        address.setSingleLine(); address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        page.addView(address);
        EditText port = new EditText(owner); port.setHint("Base port"); port.setText("7878");
        port.setInputType(InputType.TYPE_CLASS_NUMBER); page.addView(port);
        Button manual = QuestUi.button(owner, "Use this USB address", false); page.addView(manual);
        manual.setOnClickListener(v -> {
            try {
                HostEndpoint target = HostEndpoint.parse(address.getText().toString(), port.getText().toString());
                UsbEndpoint.scoped(target.host, 1); // Syntax only; actual scope always comes from the USB callback.
                transfer(target);
            } catch (IOException | IllegalArgumentException invalid) {
                address.setError("Enter a link-local fe80:: address, without the % interface, and a valid base port.");
            }
        });
        dialog = new AlertDialog.Builder(owner).setTitle("USB cable connected").setView(scroll)
                .setNegativeButton("Cancel", (d,w) -> cancel()).create();
        dialog.setOnCancelListener(d -> cancel()); dialog.show();
        if (Build.VERSION.SDK_INT >= 34) {
            discovery = new UsbDiscovery(owner, network, endpoint -> {
                Button peer = QuestUi.button(owner, endpoint.key(), true);
                peers.addView(peer); peer.setOnClickListener(v -> transfer(endpoint));
            });
            discovery.start();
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
        if (Build.VERSION.SDK_INT >= 34 && discovery != null) { discovery.close(); discovery = null; }
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        if (link != null) { link.close(); link = null; }
    }
}
