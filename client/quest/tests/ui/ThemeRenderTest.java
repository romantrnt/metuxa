package com.metashare.client;

import android.app.AlertDialog;
import android.app.Activity;
import android.graphics.Rect;
import android.widget.FrameLayout;
import android.content.Intent;
import android.os.Looper;
import org.robolectric.Shadows;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ThemeRenderTest {
    @Test public void wideLauncher() throws Exception { exercise("wide", 1200, 1000, 1f); }
    @Test public void narrowLauncher() throws Exception { exercise("narrow", 480, 1000, 1f); }
    @Test public void largeFontLauncher() throws Exception { exercise("large-font", 360, 800, 1.5f); }

    @Test public void connectionActionsAreVisibleAndDiscoveryNeverDials() throws Exception {
        for (int[] size : new int[][] {{1280,720,100},{1280,720,150},{640,360,150},{360,225,150}}) {
            int width = size[0], height = size[1];
            RuntimeEnvironment.setQualifiers("w" + width + "dp-h" + height + "dp-mdpi");
            RuntimeEnvironment.setFontScale(size[2] / 100f);
            android.app.Application app = RuntimeEnvironment.getApplication();
            new AppSettings(app).preferences.edit().clear().commit();
            ConnectionCoordinator.INSTANCE.disconnect();
            ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class,
                    new Intent(app, MainActivity.class).putExtra("manage", true));
            MainActivity activity = controller.create().get();
            ReflectionHelpers.setField(activity, "scanned", true);
            controller.start().resume().visible();
            try {
                ScrollView scroll = (ScrollView)((ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0);
                layout(scroll, width, height);
                for (String field : new String[] {"host", "port", "token", "fingerprint"}) {
                    EditText input = ReflectionHelpers.getField(activity, field);
                    assertFalse("Manual " + field + " must not open the keyboard", input.isShown() || input.hasFocus());
                }
                for (String action : new String[] {"Local network", "USB cable", "Private VPN"}) {
                    Button route = findDescription(scroll, action, Button.class);
                    assertNotNull(action, route);
                    assertInViewport(scroll, route);
                }
                // Synthetic hints from the released and updated wire formats.
                // Discovery may suggest a route but never starts a handshake.
                DiscoveryClient first = ReflectionHelpers.callInstanceMethod(activity, "prepareSearch");
                DiscoveryClient.Listener stale = scanResults(activity, first);
                DiscoveryClient current = ReflectionHelpers.callInstanceMethod(activity, "prepareSearch");
                DiscoveryClient.Listener results = scanResults(activity, current);
                stale.found(new HostEndpoint("192.0.2.9", 7878), 2, "Old result");
                stale.complete("Stale");
                assertNull(find(scroll, "Old result", TextView.class));
                assertSame(current, ReflectionHelpers.getField(activity, "discovery"));
                results.found(new HostEndpoint("192.0.2.10", 7878), 2, "Desk", discoveryHint(6));
                results.found(new HostEndpoint("192.0.2.11", 7878), 2, "B".repeat(64), discoveryHint(13));
                results.found(new HostEndpoint("192.0.2.12", 7878), 1, "Other");
                results.complete("Complete");
                layout(scroll, width, height);
                Button connect = find(scroll, "Connect or remember", Button.class);
                assertNotNull(connect);
                if (width >= 640) assertInViewport(scroll, connect);
                save(scroll, "connect-" + width + "x" + height + "-" + size[2]);

                inspectControls(scroll, width);
                assertNotNull(find(scroll, "Pair once", Button.class));
                assertNull(ConnectionCoordinator.INSTANCE.current());
                assertNull(ReflectionHelpers.getField(activity, "discovery"));
                assertTrue(find(scroll, "Choose pairing mode", Button.class).performClick());
                AlertDialog mode = ShadowAlertDialog.getLatestAlertDialog();
                assertTrue(mode.isShowing());
                View chooser = mode.getWindow().getDecorView();
                layout(chooser, Math.min(560, width - 32), Math.min(420, height - 30));
                assertNotNull(find(chooser, "Yes, connect or remember", Button.class));
                assertNotNull(find(chooser, "No, pair once", Button.class));
                inspectControls(chooser, width);
                mode.cancel(); Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertNull(ConnectionCoordinator.INSTANCE.current());

                scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
                String text = ConnectionFailure.Stage.COMPARE.display();
                ReflectionHelpers.callInstanceMethod(activity, "showStatus",
                        ReflectionHelpers.ClassParameter.from(String.class, text),
                        ReflectionHelpers.ClassParameter.from(boolean.class, true));
                layout(scroll, width, height);
                scroll.getViewTreeObserver().dispatchOnPreDraw();
                TextView error = find(scroll, text, TextView.class);
                assertNotNull(error);
                assertTrue("Connection failure must not remain above the viewport", error.getLocalVisibleRect(new Rect()));
            } finally {
                controller.pause().stop().destroy();
            }
        }
    }
    private static void assertInViewport(ScrollView scroll, View button) {
        Rect bounds = new Rect(0, 0, button.getWidth(), button.getHeight());
        scroll.offsetDescendantRectToMyCoords(button, bounds);
        bounds.offset(-scroll.getScrollX(), -scroll.getScrollY());
        assertTrue("Action is clipped: " + ((TextView)button).getText() + " " + bounds,
                bounds.left >= 0 && bounds.top >= 0 && bounds.right <= scroll.getWidth() && bounds.bottom <= scroll.getHeight());
    }
    private static LanDiscoveryOffer.Hint discoveryHint(int flags) {
        int cookie = LanDiscoveryOffer.cookie(1);
        java.nio.ByteBuffer packet = java.nio.ByteBuffer.allocate(88).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        packet.put(LanDiscoveryOffer.probe(cookie)).putShort(12, (short)7878).putShort(14, (short)2);
        packet.putInt(80, cookie).putInt(84, flags);
        return LanDiscoveryOffer.parse(packet.array(), 0, packet.capacity(), cookie).hint;
    }
    private static DiscoveryClient.Listener scanResults(MainActivity activity, DiscoveryClient current) {
        return ReflectionHelpers.callInstanceMethod(activity, "scanResults",
                ReflectionHelpers.ClassParameter.from(DiscoveryClient.class, current));
    }

    @Test public void usbOnlyBindsTheRequestedLinkAndClosesOnDisconnect() throws Exception {
        android.net.NetworkRequest spec = UsbNetwork.spec();
        assertTrue(spec.hasTransport(android.net.NetworkCapabilities.TRANSPORT_USB));
        assertFalse(spec.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET));
        assertFalse(spec.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_TRUSTED));
        android.app.Application app = RuntimeEnvironment.getApplication();
        UsbNetwork link = new UsbNetwork(app);
        try { link.resolve("fe80::3"); fail("Cannot route before OS consent"); }
        catch (java.io.IOException expected) { /* no network */ }
        ConnectionCoordinator coordinator = new ConnectionCoordinator();
        RememberedPeer peer = new RememberedPeer(app, "a".repeat(64), link);
        HostEndpoint address = new HostEndpoint("fe80::3", 7878);
        ConnectionCoordinator.Connection cable = coordinator.connectRemembered(address, peer, false, 2);
        assertNull(cable.token); assertTrue(coordinator.matches(cable.generation));
        coordinator.disconnect();
        try { link.resolve("fe80::3"); fail("No fallback to Wi-Fi after unplug"); }
        catch (java.io.IOException expected) { /* no network */ }
        boolean[] stale = {false};
        link.watch(() -> stale[0] = true); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(stale[0]);
        assertNull(coordinator.current());
    }
    @Test public void rememberedPCsAreDistinctFromManualProfiles() throws Exception {
        RuntimeEnvironment.setQualifiers("w480dp-h900dp-mdpi"); RuntimeEnvironment.setFontScale(1f);
        android.app.Application app = RuntimeEnvironment.getApplication();
        AppSettings preferences = new AppSettings(app);
        preferences.preferences.edit().clear().commit(); preferences.flag("discover_on_open", false);
        String pin = "1a2b3c4d" + new String(new char[56]).replace('\0', 'e');
        java.io.File record = new java.io.File(app.getNoBackupFilesDir(), "metuxa.trust.v2." + pin);
        assertTrue(record.createNewFile());
        try {
            // A stale record can be listed and forgotten, never used as a credential.
            assertTrue(AndroidPeerKeys.hosts(app).contains(pin));
            assertTrue(AndroidPeerKeys.contains(app, pin));
            try { AndroidPeerKeys.load(app, pin); fail("Malformed record cannot authorize a PC"); }
            catch (java.security.GeneralSecurityException expected) { /* no fallback */ }
            HostEndpoint previous = new HostEndpoint("192.0.2.1", 7878);
            TrustedDevicesDialog.rememberAddress(app, pin, previous, PeerRoute.LAN);
            android.content.SharedPreferences hints = app.getSharedPreferences("metuxa_route_hints",
                    android.content.Context.MODE_PRIVATE);
            hints.edit().putString(pin + ".vpn", "10.77.0.3").putInt(pin + ".vpn.port", 7980).commit();
            try (UsbNetwork cable = new UsbNetwork(app)) {
                TrustedDevicesDialog.rememberAddress(app, pin, new HostEndpoint("fe80::4", 7878), cable);
            }
            assertEquals(previous.host, hints.getString(pin, ""));
            assertEquals("10.77.0.3", hints.getString(pin + ".vpn", ""));
            ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class,
                new Intent(app, MainActivity.class).putExtra("manage", true)).create().start().resume().visible();
            View root = ((ViewGroup) controller.get().findViewById(android.R.id.content)).getChildAt(0);
            layout(root, 480, 900);
            Button trusted = find(root, "Remembered PCs", Button.class);
            assertNotNull(trusted);
            Button profiles = find(root, "Saved token profiles", Button.class);
            assertNotNull(profiles); assertNotSame(trusted, profiles);
            assertTrue(trusted.isShown()); assertFalse("Manual tokens are optional", profiles.isShown());
            assertNotNull(find(root, "USB cable", Button.class));
            assertNotNull(find(root, "Private VPN", Button.class));
            trusted.performClick();
            Button forget = null;
            for (int i=0; i<100 && forget==null; i++) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
                if (dialog != null) forget = find(dialog.getWindow().getDecorView(), "Forget PC  1a2b 3c4d", Button.class);
                if (forget==null) Thread.sleep(10);
            }
            assertNotNull("Remembered identity, not address, shown", forget);
            View chooser = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
            assertNotNull(find(chooser, "Connect to " + previous.key(), Button.class));
            assertNull(find(chooser, "Connect to 10.77.0.3:7980", Button.class));
            assertNull(ConnectionCoordinator.INSTANCE.current());
            forget.performClick();
            AlertDialog ask = ShadowAlertDialog.getLatestAlertDialog();
            ask.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(AndroidPeerKeys.contains(app, pin));
            controller.pause().stop().destroy();
            AndroidPeerKeys.forget(app, pin);
            assertFalse(AndroidPeerKeys.contains(app, pin));
        } finally {
            app.getSharedPreferences("metuxa_route_hints", android.content.Context.MODE_PRIVATE).edit().clear().commit();
            if (record.exists()) assertTrue(record.delete());
        }
    }
    @Test public void stablePackageLabelsAndVersionedUi() throws Exception {
        RuntimeEnvironment.setQualifiers("w480dp-h900dp-mdpi"); RuntimeEnvironment.setFontScale(1f);
        android.app.Application app = RuntimeEnvironment.getApplication();
        android.content.pm.PackageManager pm = app.getPackageManager();
        String packageName = app.getPackageName();
        assertEquals("io.github.romantrnt.metuxa", packageName);
        assertEquals("metuxa 🐧", pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString());
        for (Class<?> type : new Class<?>[] {MainActivity.class, StreamActivity.class, MonitorActivity.class}) {
            android.content.pm.ActivityInfo info = pm.getActivityInfo(new android.content.ComponentName(app, type), 0);
            assertEquals("Manifest activity label stays version-free", "metuxa 🐧", info.loadLabel(pm).toString());
        }
        Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName);
        android.content.pm.ResolveInfo resolved = pm.resolveActivity(launch, 0);
        assertNotNull(resolved); assertEquals(MainActivity.class.getName(), resolved.activityInfo.name);
        assertEquals("Launcher intent label stays version-free", "metuxa 🐧", resolved.loadLabel(pm).toString());
        String version = "metuxa v" + pm.getPackageInfo(packageName, 0).versionName;
        assertEquals("Runtime text follows the packaged version", version, app.getString(R.string.app_version_label));
        AppSettings preferences = new AppSettings(app); preferences.preferences.edit().clear().commit(); preferences.flag("discover_on_open", false);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, new Intent(app, MainActivity.class).putExtra("manage", true)).create().start().resume().visible();
        MainActivity activity = controller.get(); assertEquals("metuxa 🐧", activity.getTitle().toString());
        View root = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0); layout(root, 480, 900);
        assertHeaderVersion(root, app.getString(R.string.app_version));
        openMenu(root, "Settings"); AlertDialog settings = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("Settings retains the installed version", find(settings.getWindow().getDecorView(), version, TextView.class));
        settings.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        controller.recreate(); activity = controller.get();
        assertEquals("Runtime title survives recreation", "metuxa 🐧", activity.getTitle().toString());
        root = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        assertHeaderVersion(root, app.getString(R.string.app_version));
        openMenu(root, "Settings"); settings = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("Settings version survives recreation", find(settings.getWindow().getDecorView(), version, TextView.class));
        settings.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Runtime titles do not change package metadata", "metuxa 🐧", pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString());
        assertEquals("Runtime titles do not change launcher metadata", "metuxa 🐧", pm.resolveActivity(launch, 0).loadLabel(pm).toString());
        openMenu(root, "About"); AlertDialog about = ShadowAlertDialog.getLatestAlertDialog();
        controller.pause().stop().destroy(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse("Destroyed launcher closes About", about.isShowing());
    }

    @Test public void updateArchiveRejectsOtherPackagesAndUnsignedApks() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        String version = context.getString(R.string.app_version);
        int code = (int) context.getPackageManager().getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
        String[] payload = {"metuxa-update-v1", "version=" + version, "version_code=" + code, "protocol_min=5", "protocol_max=5",
            "android_size=123", "android_sha256=" + "a".repeat(64), "linux_size=456", "linux_sha256=" + "b".repeat(64)};
        // This test isolates the archive gate; manifest signature tests use the real verifier separately.
        UpdateManifest manifest = ReflectionHelpers.callConstructor(UpdateManifest.class, ReflectionHelpers.ClassParameter.from(String[].class, payload));
        android.content.pm.PackageInfo archive = new android.content.pm.PackageInfo();
        archive.versionName = version; archive.setLongVersionCode(code);
        File path = new File(context.getCacheDir(), "identity-test.apk");
        java.lang.reflect.Method verify = UpdateManager.class.getDeclaredMethod("verifyArchive", File.class, UpdateManifest.class); verify.setAccessible(true);
        try (UpdateManager updater = new UpdateManager(context)) {
            for (String id : new String[] {"dev.metuxa.quest", "com.metashare.client", "io.github.romantrnt.metuxa.pilot", "io.github.romantrnt.other"}) {
                archive.packageName = id; Shadows.shadowOf(context.getPackageManager()).setPackageArchiveInfo(path.getAbsolutePath(), archive);
                assertArchiveRejected(verify, updater, path, manifest, "APK identity/version does not match signed release");
            }
            archive.packageName = context.getPackageName(); archive.setLongVersionCode(code - 1);
            Shadows.shadowOf(context.getPackageManager()).setPackageArchiveInfo(path.getAbsolutePath(), archive);
            assertArchiveRejected(verify, updater, path, manifest, "APK identity/version does not match signed release");
            archive.setLongVersionCode(code); archive.versionName = "0.0.1";
            assertArchiveRejected(verify, updater, path, manifest, "APK identity/version does not match signed release");
            archive.versionName = version;
            assertArchiveRejected(verify, updater, path, manifest, "Unexpected APK signer");
        }
    }
    private static void assertArchiveRejected(java.lang.reflect.Method verify, UpdateManager updater, File path, UpdateManifest manifest, String expected) throws Exception {
        try { verify.invoke(updater, path, manifest); fail("Untrusted APK was accepted"); }
        catch (java.lang.reflect.InvocationTargetException error) {
            assertTrue(error.getCause() instanceof SecurityException); assertEquals(expected, error.getCause().getMessage());
        }
    }

    @Test public void toolbarLayoutsAndActions() throws Exception {
        for (int width : new int[] { 800, 360 }) {
            RuntimeEnvironment.setQualifiers("w" + width + "dp-h200dp-night-mdpi");
            RuntimeEnvironment.setFontScale(width == 360 ? 1.5f : 1f);
            ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
            Activity activity = controller.get(); activity.setTheme(R.style.MetuxaTheme); controller.create();
            new AppSettings(activity).preferences.edit().clear().commit();
            FrameLayout root = new FrameLayout(activity); root.setBackgroundColor(QuestUi.BACKGROUND); activity.setContentView(root);
            int[] calls = new int[7];
            QuestToolbar toolbar = new QuestToolbar(activity, root, true, new QuestToolbar.Callbacks() {
                public void onScreenCountRequested(int count) { calls[0] = count; }
                public void onKeyboardRequested() { calls[1]++; }
                public void onPointerToggle() { calls[2]++; }
                public void onSettingsRequested() { calls[3]++; }
                public void onDisconnectRequested() { calls[4]++; }
                public void onOrientationRequested() { calls[5]++; }
                public void onAboutRequested() { calls[6]++; }
            });
            controller.start().resume().visible(); toolbar.setScreenCount(2, 3);
            layout(root, width, QuestToolbar.height(activity) + 16);
            save(root, "toolbar-" + width);
            TextView compact = find(root, "Screens", TextView.class); assertNotNull(compact);
            assertEquals(width == 360 ? View.VISIBLE : View.INVISIBLE, compact.getVisibility());
            Button disconnect = find(root, "Disconnect", Button.class); assertNotNull(disconnect);
            Rect bounds = new Rect(0, 0, disconnect.getWidth(), disconnect.getHeight()); root.offsetDescendantRectToMyCoords(disconnect, bounds);
            assertTrue("Disconnect stays visible", bounds.left >= 0 && bounds.right <= width && bounds.top >= 0 && bounds.bottom <= root.getHeight());
            find(root, "+", Button.class).performClick(); assertEquals(3, calls[0]);
            find(root, "−", Button.class).performClick(); assertEquals(1, calls[0]);
            find(root, "Keyboard", Button.class).performClick(); assertEquals(1, calls[1]);
            toolbar.setInputOptions(InputOptions.preset(InputOptions.VIEW_ONLY));
            assertFalse(find(root, "Keyboard off", Button.class).isEnabled());
            find(root, "Pointer settings", Button.class).performClick(); assertEquals(1, calls[3]);
            disconnect.performClick(); assertEquals(1, calls[4]);
            Button more = findDescription(root, "More options", Button.class); assertNotNull(more); more.performClick();
            android.widget.PopupMenu menu = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu(); assertNotNull(menu);
            org.robolectric.shadows.ShadowPopupMenu menuShadow = Shadows.shadowOf(menu);
            menuShadow.getOnMenuItemClickListener().onMenuItemClick(menu.getMenu().findItem(1)); assertEquals(2,calls[3]);
            menuShadow.getOnMenuItemClickListener().onMenuItemClick(menu.getMenu().findItem(2)); assertEquals(1,calls[5]);
            menuShadow.getOnMenuItemClickListener().onMenuItemClick(menu.getMenu().findItem(8)); assertEquals(1,calls[6]);
            assertNull("Settings is available through overflow only", find(root,"Settings",Button.class)); menu.dismiss();
            layout(root, width, QuestToolbar.height(activity) + 16); save(root, "toolbar-view-only-" + width);
            controller.pause().stop().destroy();
        }
    }

    @Test public void settingsPersistAndThemesRender() throws Exception {
        for (int theme : new int[] {0, 1, 2}) {
            RuntimeEnvironment.setQualifiers("w480dp-h900dp-notnight-mdpi"); RuntimeEnvironment.setFontScale(1f);
            AppSettings preferences = new AppSettings(RuntimeEnvironment.getApplication()); preferences.preferences.edit().clear().commit(); preferences.integer("theme", theme);
            ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, new Intent(RuntimeEnvironment.getApplication(), MainActivity.class).putExtra("manage", true));
            MainActivity activity = controller.create().get(); ReflectionHelpers.setField(activity, "scanned", true); controller.start().resume().visible();
            View main = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0); layout(main,480,900);
            int expected = theme == 0 ? 0xff181818 : 0xfff3f3f3;
            assertEquals("Theme resources", expected, QuestUi.color(activity,R.color.quest_background));
            openMenu(main, "Settings"); AlertDialog settings = ShadowAlertDialog.getLatestAlertDialog();
            layout(settings.getWindow().getDecorView(),448,840); save(settings.getWindow().getDecorView(),"settings-theme-"+theme);
            CompoundButton awake = find(settings.getWindow().getDecorView(),"Keep the display awake while connected",CompoundButton.class); awake.performClick();
            assertFalse(new AppSettings(activity).keepAwake());
            CompoundButton updates = find(settings.getWindow().getDecorView(),"Check for updates when the launcher opens",CompoundButton.class); updates.performClick();
            CompoundButton downloads = find(settings.getWindow().getDecorView(),"Download verified updates automatically",CompoundButton.class); assertTrue(downloads.isEnabled());
            updates.performClick(); assertFalse(downloads.isEnabled());
            settings.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse(settings.isShowing());
            openMenu(main, "About"); AlertDialog about = ShadowAlertDialog.getLatestAlertDialog();
            layout(about.getWindow().getDecorView(), 448, 740); save(about.getWindow().getDecorView(), "about-theme-" + theme);
            assertHeaderVersion(about.getWindow().getDecorView(), activity.getString(R.string.app_version));
            about.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse(about.isShowing());
            AppSettings persisted = new AppSettings(activity); persisted.rotation("192.0.2.1:7878",0,270); persisted.rotation("192.0.2.1:7878",1,90);
            assertEquals(270,new AppSettings(activity).rotation("192.0.2.1:7878",0)); assertEquals(90,persisted.rotation("192.0.2.1:7878",1)); assertEquals(0,persisted.rotation("192.0.2.2:7878",0));
            controller.pause().stop().destroy();
        }
    }
    @Test public void largeFontSettingsCanScrollToLastControl() throws Exception {
        RuntimeEnvironment.setQualifiers("w360dp-h800dp-mdpi"); RuntimeEnvironment.setFontScale(1.5f);
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication()); settings.preferences.edit().clear().commit(); settings.flag("discover_on_open", false);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, new Intent(RuntimeEnvironment.getApplication(), MainActivity.class).putExtra("manage", true)).create().start().resume().visible();
        MainActivity activity = controller.get();
        View root = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0); layout(root, 360, 800);
        openMenu(root, "Settings"); AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        View decor = dialog.getWindow().getDecorView(); layout(decor, 328, 740); save(decor, "settings-large-font-top");
        Button updates = find(decor, "Check for updates", Button.class); assertNotNull(updates);
        View parent = updates; while (!(parent instanceof ScrollView)) parent = (View) parent.getParent();
        ScrollView scroll = (ScrollView) parent; scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        save(decor, "settings-large-font-bottom");
        // A standalone Robolectric dialog has no real display-visible bounds.
        // Verify the actual ScrollView coordinates and its rendered viewport instead.
        assertTrue("Last settings control has scrolled into view", updates.getTop() >= scroll.getScrollY());
        assertTrue("Last settings control fits in the viewport", updates.getBottom() <= scroll.getScrollY() + scroll.getHeight());
        assertTrue(updates.isEnabled());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse(dialog.isShowing());
        controller.pause().stop().destroy();
    }

    @Test public void formSurvivesThemeRecreation() {
        RuntimeEnvironment.setQualifiers("w480dp-h900dp-notnight-mdpi"); RuntimeEnvironment.setFontScale(1f);
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication()); settings.preferences.edit().clear().commit(); settings.flag("discover_on_open",false);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class,new Intent(RuntimeEnvironment.getApplication(),MainActivity.class).putExtra("manage",true)).create().start().resume().visible();
        MainActivity first=controller.get(); ((EditText)ReflectionHelpers.getField(first,"host")).setText("192.0.2.7"); ((EditText)ReflectionHelpers.getField(first,"token")).setText("0123456789abcdef0123456789abcdef");
        settings.integer("theme",1);controller.recreate();MainActivity recreated=controller.get();
        assertEquals("192.0.2.7",((EditText)ReflectionHelpers.getField(recreated,"host")).getText().toString());
        assertEquals("0123456789abcdef0123456789abcdef",((EditText)ReflectionHelpers.getField(recreated,"token")).getText().toString());
        assertEquals(0xfff3f3f3,QuestUi.color(recreated,R.color.quest_background));assertNull(ConnectionCoordinator.INSTANCE.current());
        controller.pause().stop().destroy();
    }

    @Test public void remoteTouchRestoresKeyboardFocus() {
        RuntimeEnvironment.setQualifiers("w600dp-h400dp-mdpi");RuntimeEnvironment.setFontScale(1f);
        ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).create();Activity activity=controller.get();
        new AppSettings(activity).preferences.edit().clear().commit();FrameLayout root=new FrameLayout(activity);activity.setContentView(root);
        // ShadowActivity.getCurrentFocus is a stored stub, unlike Window.findFocus.
        // Keep it synchronized with genuine View focus changes for this controller test.
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((old,next)->Shadows.shadowOf(activity).setCurrentFocus(next));
        RemoteSurfaceView surface=new RemoteSurfaceView(activity);surface.setFocusableInTouchMode(true);root.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        Button local=QuestUi.button(activity,"Local control",false);local.setFocusableInTouchMode(true);root.addView(local,new FrameLayout.LayoutParams(140,48,android.view.Gravity.TOP));
        int[] keys={0};RemoteInputController input=new RemoteInputController(activity,root,surface,new RemoteInputController.Listener(){
            public void onPointerInput(RemoteInputController.PointerEvent e){} public void onInputPolicy(InputOptions o){} public void onTextInput(String text){}
            public void onKeyInput(int key,boolean pressed){keys[0]++;} public void releasePointer(){} public void releaseAll(){}
        });controller.start().resume().visible().windowFocusChanged(true);input.setResumed(true);input.setWindowFocused(true);layout(root,600,400);local.requestFocus();assertSame(local,activity.getCurrentFocus());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(5));long now=android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,300,200,0);root.dispatchTouchEvent(down);down.recycle();assertSame(surface,activity.getCurrentFocus());
        android.view.KeyEvent key=new android.view.KeyEvent(now,now+1,android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_A,0);
        assertTrue(input.handleKey(key));assertEquals(1,keys[0]);
        input.showKeyboard();View keyboard=activity.getCurrentFocus();assertNotSame(surface,keyboard);
        down=android.view.MotionEvent.obtain(now+2,now+2,android.view.MotionEvent.ACTION_DOWN,300,200,0);root.dispatchTouchEvent(down);down.recycle();assertSame(keyboard,activity.getCurrentFocus());
        input.release();controller.pause().stop().destroy();
    }

    @Test public void systemThemeFollowsDayAndNight() {
        RuntimeEnvironment.setQualifiers("w480dp-h900dp-notnight-mdpi");RuntimeEnvironment.setFontScale(1f);
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication());settings.preferences.edit().clear().commit();settings.integer("theme",2);settings.flag("discover_on_open",false);
        ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class,new Intent(RuntimeEnvironment.getApplication(),MainActivity.class).putExtra("manage",true)).create().start().resume().visible();
        for(int mode:new int[]{android.content.res.Configuration.UI_MODE_NIGHT_YES,android.content.res.Configuration.UI_MODE_NIGHT_NO}) {
            android.content.res.Configuration config=new android.content.res.Configuration(controller.get().getResources().getConfiguration());config.uiMode=(config.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)|mode;
            controller.configurationChange(config);Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(mode==android.content.res.Configuration.UI_MODE_NIGHT_YES?0xff181818:0xfff3f3f3,QuestUi.color(controller.get(),R.color.quest_background));
        }
        controller.pause().stop().destroy();
    }

    @Test public void rotatedSurfaceMapsRealAndroidTouchAndHover() {
        RuntimeEnvironment.setQualifiers("w600dp-h500dp-mdpi"); RuntimeEnvironment.setFontScale(1f);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).create().start().resume().visible(); Activity activity = controller.get();
        FrameLayout root = new FrameLayout(activity); activity.setContentView(root); RemoteSurfaceView surface = new RemoteSurfaceView(activity); surface.setFocusableInTouchMode(true); surface.setClickable(true);
        root.addView(surface,new FrameLayout.LayoutParams(160,90,android.view.Gravity.CENTER));
        float[] local = new float[2];
        surface.setOnTouchListener((v,e)->{local[0]=e.getX()/v.getWidth();local[1]=e.getY()/v.getHeight();return true;});
        surface.setOnHoverListener((v,e)->{local[0]=e.getX()/v.getWidth();local[1]=e.getY()/v.getHeight();return true;});
        for(int angle : new int[]{0,90,180,270}) for(int width : new int[]{600,300}) {
            surface.setMonitorRotation(angle); int[] size=MonitorGeometry.fit(width,500,1600,900,angle);
            surface.setLayoutParams(new FrameLayout.LayoutParams(size[0],size[1],android.view.Gravity.CENTER)); layout(root,width,500);
            float sx=.23f,sy=.67f; int visibleWidth=angle%180==0?surface.getWidth():surface.getHeight(),visibleHeight=angle%180==0?surface.getHeight():surface.getWidth();
            float x=width/2f+(sx-.5f)*visibleWidth,y=250+(sy-.5f)*visibleHeight; float[] expected=MonitorGeometry.inverse(sx,sy,angle);
            android.view.MotionEvent touch=android.view.MotionEvent.obtain(1,2,android.view.MotionEvent.ACTION_DOWN,x,y,0); touch.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            assertTrue(root.dispatchTouchEvent(touch)); touch.recycle(); assertEquals(expected[0],local[0],.006f);assertEquals(expected[1],local[1],.006f);
            android.view.MotionEvent up=android.view.MotionEvent.obtain(1,3,android.view.MotionEvent.ACTION_UP,x,y,0);root.dispatchTouchEvent(up);up.recycle();
            android.view.MotionEvent hover=pointerHover(x,y);

            assertTrue("Hover dispatched at " + angle + " degrees",root.dispatchGenericMotionEvent(hover));hover.recycle();assertEquals(expected[0],local[0],.006f);assertEquals(expected[1],local[1],.006f);
        }
        controller.pause().stop().destroy();
    }
    @Test public void overlayHandleTimersAndTouchFallback() throws Exception {
        RuntimeEnvironment.setQualifiers("w600dp-h400dp-night-mdpi");RuntimeEnvironment.setFontScale(1f);
        ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).create().start().resume().visible();Activity activity=controller.get();
        AppSettings prefs=new AppSettings(activity);prefs.preferences.edit().clear().commit();prefs.integer("hide_delay",2);
        int[] localInput={0},remoteTouches={0}; PanelOverlay root=new PanelOverlay(activity,()->localInput[0]++);activity.setContentView(root);
        View video=new View(activity);video.setOnTouchListener((v,e)->{remoteTouches[0]++;return true;});root.addView(video,new FrameLayout.LayoutParams(-1,-1));
        TextView top=QuestUi.text(activity,"Monitor 1 · layout test",14,QuestUi.color(activity,R.color.quest_text));root.addView(top,new FrameLayout.LayoutParams(-1,64,android.view.Gravity.TOP));
        QuestToolbar toolbar = new QuestToolbar(activity,root,true,new QuestToolbar.Callbacks() {
            public void onScreenCountRequested(int count){} public void onKeyboardRequested(){} public void onPointerToggle(){} public void onSettingsRequested(){} public void onDisconnectRequested(){}
        });
        View bottom=toolbar.view();root.panels(top,bottom);layout(root,600,400);
        assertTrue(find(root, "Screens", TextView.class).getWidth() > 0);
        assertTrue(bottom.getBackground() instanceof android.graphics.drawable.GradientDrawable);
        android.graphics.drawable.GradientDrawable background = (android.graphics.drawable.GradientDrawable) bottom.getBackground();
        assertEquals(16f, background.getCornerRadius(), .01f); prefs.integer("panel_opacity", 70); root.configure();
        assertSame(background, bottom.getBackground()); assertEquals(70 * 255 / 100, android.graphics.Color.alpha(background.getColor().getDefaultColor()));
        assertEquals(400,video.getHeight());assertEquals(View.VISIBLE,bottom.getVisibility());
        Button settingsButton = findDescription(root,"More options",Button.class); settingsButton.setFocusableInTouchMode(true); int beforeFocus=localInput[0]; settingsButton.requestFocus();
        assertTrue("Native control focus releases remote input",localInput[0]>beforeFocus);settingsButton.clearFocus();root.setFocusableInTouchMode(true);root.requestFocus();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3));assertEquals(View.INVISIBLE,bottom.getVisibility());
        Button handle=find(root,"Controls",Button.class);assertNotNull(handle);assertTrue(handle.getHeight()>=48);handle.performClick();assertEquals(View.VISIBLE,bottom.getVisibility());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(10));assertEquals(View.VISIBLE,bottom.getVisibility());
        layout(root,600,400);save(root,"monitor-controls-pinned");find(root,"Hide controls",Button.class).performClick();assertEquals(View.INVISIBLE,bottom.getVisibility());
        android.view.MotionEvent event=android.view.MotionEvent.obtain(1,2,android.view.MotionEvent.ACTION_DOWN,200,200,0);root.dispatchTouchEvent(event);event.recycle();assertEquals(1,remoteTouches[0]);
        prefs.integer("top_bar",PanelVisibility.HOVER);root.configure();android.view.MotionEvent hover=pointerHover(10,2);root.dispatchGenericMotionEvent(hover);hover.recycle();assertEquals(View.VISIBLE,top.getVisibility());
        root.resumed(false);root.close();Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(20));controller.pause().stop().destroy();
    }

    @Test public void desktopOrientationAndLegacyImageRotation() throws Exception {
        RuntimeEnvironment.setQualifiers("w1200dp-h1000dp-mdpi"); RuntimeEnvironment.setFontScale(1f);
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication()); settings.preferences.edit().clear().commit();
        settings.rotation("192.0.2.1:7878", 0, 90); // v0.3.0 used this as a texture rotation.
        ConnectionCoordinator coordinator = ConnectionCoordinator.INSTANCE;
        ConnectionCoordinator.Connection connection = coordinator.connect(new HostEndpoint("192.0.2.1", 7878), "0".repeat(64), "0".repeat(32), false, 1);
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), StreamActivity.class).putExtra("generation", connection.generation);
        // Do not attach the TextureView or invoke surface availability: no media, sockets or discovery.
        ActivityController<StreamActivity> controller = Robolectric.buildActivity(StreamActivity.class, intent).create();
        StreamActivity activity = controller.get(); RemoteSurfaceView surface = ReflectionHelpers.getField(activity, "surface");
        assertEquals("metuxa 🐧", activity.getTitle().toString());
        assertEquals("Legacy image rotation must not tilt physical desktops", 0f, surface.getRotation(), 0f);
        ReflectionHelpers.callInstanceMethod(activity, "updateStreamSize", ReflectionHelpers.ClassParameter.from(int.class, 1080), ReflectionHelpers.ClassParameter.from(int.class, 1920));
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.getRequestedOrientation());
        assertArrayEquals(new int[] {1080, 1920}, settings.streamSize("192.0.2.1:7878", 0));
        ReflectionHelpers.setField(activity, "displaySource", "physical");
        ReflectionHelpers.callInstanceMethod(activity, "chooseOrientation"); AlertDialog explanation = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(Shadows.shadowOf(explanation).getMessage().toString().contains("mirrors the physical monitor exactly"));
        layout(explanation.getWindow().getDecorView(), 520, 420); save(explanation.getWindow().getDecorView(), "physical-display-info"); explanation.dismiss();
        ReflectionHelpers.setField(activity, "displaySource", "virtual"); ReflectionHelpers.setField(activity, "orientationSupported", true);
        ReflectionHelpers.callInstanceMethod(activity, "chooseOrientation"); AlertDialog choice = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Portrait", choice.getListView().getAdapter().getItem(1));
        choice.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse(choice.isShowing());
        assertFalse(ReflectionHelpers.getField(activity, "orientationPending")); assertNull(ReflectionHelpers.getField(activity, "stream"));
        ReflectionHelpers.callInstanceMethod(activity, "updateStreamSize", ReflectionHelpers.ClassParameter.from(int.class, 1920), ReflectionHelpers.ClassParameter.from(int.class, 1080));
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.getRequestedOrientation());
        assertEquals(0f, surface.getRotation(), 0f);
        ReflectionHelpers.callInstanceMethod(activity, "displayResult", ReflectionHelpers.ClassParameter.from(String.class, "restart_required"), ReflectionHelpers.ClassParameter.from(int.class, 0), ReflectionHelpers.ClassParameter.from(int.class, 0));
        ReflectionHelpers.callInstanceMethod(activity, "showStatus", ReflectionHelpers.ClassParameter.from(String.class, "View-only: remote input is disabled on the server"));
        TextView status = ReflectionHelpers.getField(activity, "status"); assertTrue(status.getText().toString().contains("could not be restored"));
        assertFalse(ReflectionHelpers.getField(activity, "orientationSupported"));
        ReflectionHelpers.callInstanceMethod(activity, "showAbout"); AlertDialog about = ShadowAlertDialog.getLatestAlertDialog();
        ReflectionHelpers.callInstanceMethod(activity, "showAbout"); assertSame(about, ShadowAlertDialog.getLatestAlertDialog());
        controller.destroy(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse("Destroyed monitor closes About", about.isShowing()); coordinator.disconnect();
    }
    @Test public void returningToActiveScreensDoesNotProbe() {
        RuntimeEnvironment.setQualifiers("w1200dp-h1000dp-mdpi"); RuntimeEnvironment.setFontScale(1f);
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication()); settings.preferences.edit().clear().commit(); settings.flag("discover_on_open", false);
        ConnectionCoordinator coordinator = ConnectionCoordinator.INSTANCE;
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, new Intent(RuntimeEnvironment.getApplication(), MainActivity.class).putExtra("manage", true)).create().start().resume().visible();
        ConnectionCoordinator.Connection connection = coordinator.connect(new HostEndpoint("192.0.2.1", 7878), "0".repeat(64), "0".repeat(32), false, 1); connection.connected = true;
        MainActivity activity = controller.get(); ReflectionHelpers.callInstanceMethod(activity, "openScreens");
        assertNull(ReflectionHelpers.getField(activity, "metadataProbe")); assertTrue(connection.primaryLaunched);
        assertEquals(StreamActivity.class.getName(), Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
        controller.pause().stop().destroy(); coordinator.disconnect();
    }

    @Test public void staleAndCancelledProbeCannotLaunchAnotherSession() {
        RuntimeEnvironment.setQualifiers("w1200dp-h1000dp-mdpi"); RuntimeEnvironment.setFontScale(1f);
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication()); settings.preferences.edit().clear().commit(); settings.flag("discover_on_open", false);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, new Intent(RuntimeEnvironment.getApplication(), MainActivity.class).putExtra("manage", true)).create().start().resume().visible();
        MainActivity activity = controller.get(); ConnectionCoordinator coordinator = ConnectionCoordinator.INSTANCE;
        ConnectionCoordinator.Connection old = coordinator.connect(new HostEndpoint("192.0.2.1", 7878), "0".repeat(64), "0".repeat(32), false, 1);
        StreamMetadataProbe probe = new StreamMetadataProbe(pin -> { throw new AssertionError("No network in state test"); });
        ReflectionHelpers.setField(activity, "metadataProbe", probe); ReflectionHelpers.setField(activity, "pendingPrimaryGeneration", old.generation);
        // A repeated Return while the first probe is pending must reuse it.
        ReflectionHelpers.callInstanceMethod(activity, "openScreens"); assertSame(probe, ReflectionHelpers.getField(activity, "metadataProbe"));
        ConnectionCoordinator.Connection replacement = coordinator.connect(new HostEndpoint("192.0.2.2", 7878), "0".repeat(64), "0".repeat(32), false, 1);
        ReflectionHelpers.callInstanceMethod(activity, "finishMetadataProbe", ReflectionHelpers.ClassParameter.from(StreamMetadataProbe.class, probe), ReflectionHelpers.ClassParameter.from(ConnectionCoordinator.Connection.class, old), ReflectionHelpers.ClassParameter.from(int[].class, new int[] {1080, 1920}));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity()); assertFalse(replacement.primaryLaunched);
        assertArrayEquals(new int[] {1280, 720}, settings.streamSize(old.endpoint.key(), 0));
        ReflectionHelpers.callInstanceMethod(activity, "cancelMetadataProbe", ReflectionHelpers.ClassParameter.from(boolean.class, true));
        ReflectionHelpers.callInstanceMethod(activity, "finishMetadataProbe", ReflectionHelpers.ClassParameter.from(StreamMetadataProbe.class, probe), ReflectionHelpers.ClassParameter.from(ConnectionCoordinator.Connection.class, replacement), ReflectionHelpers.ClassParameter.from(int[].class, new int[] {1200, 1920}));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity()); assertFalse(replacement.primaryLaunched);
        controller.pause().stop().destroy(); coordinator.disconnect();
    }

    @Test public void windowLaunchHintsAndSettingsRows() {
        RuntimeEnvironment.setQualifiers("w1200dp-h1000dp-mdpi"); RuntimeEnvironment.setFontScale(1f);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).create(); Activity activity = controller.get();
        for (int[] video : new int[][] {{1920,1080}, {1080,1920}, {1920,1200}}) {
            Rect bounds = PanelWindow.launchBounds(activity, video[0], video[1]);
            assertTrue(bounds.width() > 0 && bounds.height() > 0); assertTrue(bounds.width() <= 1200 && bounds.height() <= 1000);
            assertEquals((double) video[0] / video[1], (double) bounds.width() / bounds.height(), .003);
        }
        LinearLayout rows = QuestUi.column(activity); int[] selected = {-1}; QuestUi.choice(rows, "Theme", new String[] {"Dark", "Light", "Use headset theme"}, 0, value -> selected[0] = value);
        activity.setContentView(rows); controller.start().resume().visible(); ((Button) rows.getChildAt(0)).performClick();
        android.widget.PopupMenu popup = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu();
        Shadows.shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().findItem(2));
        assertEquals(2, selected[0]); assertTrue(((Button) rows.getChildAt(0)).getText().toString().contains("Use headset theme")); popup.dismiss();
        controller.pause().stop().destroy();
    }

    private static void assertHeaderVersion(View root, String version) {
        TextView brand = find(root, "metuxa  " + version, TextView.class); assertNotNull("Installed version appears beside the brand", brand);
        android.text.Spanned text = (android.text.Spanned) brand.getText();
        android.text.style.RelativeSizeSpan[] sizes = text.getSpans(8, text.length(), android.text.style.RelativeSizeSpan.class);
        assertEquals(1, sizes.length); assertEquals(.5f, sizes[0].getSizeChange(), 0f);
        android.text.style.ForegroundColorSpan[] colors = text.getSpans(8, text.length(), android.text.style.ForegroundColorSpan.class);
        assertEquals(1, colors.length); assertEquals(QuestUi.color(brand.getContext(), R.color.quest_muted), colors[0].getForegroundColor());
        if (brand.getLayout() != null) assertEquals("Brand and version fit together", 1, brand.getLayout().getLineCount());
    }
    private static void openMenu(View root, String label) {
        Button more = findDescription(root, "More options", Button.class); assertNotNull(more); more.performClick();
        android.widget.PopupMenu menu = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu(); assertNotNull(menu);
        for (int i = 0; i < menu.getMenu().size(); i++) {
            android.view.MenuItem item = menu.getMenu().getItem(i);
            if (label.contentEquals(item.getTitle())) {
                menu.dismiss(); Shadows.shadowOf(menu).getOnMenuItemClickListener().onMenuItemClick(item); return;
            }
        }
        fail("Missing overflow item: " + label);
    }
    private static <T extends View> T findDescription(View view, String description, Class<T> type) {
        if (type.isInstance(view) && description.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return type.cast(view);
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            T found = findDescription(((ViewGroup) view).getChildAt(i), description, type); if (found != null) return found;
        }
        return null;
    }

    private static android.view.MotionEvent pointerHover(float x,float y) {
        android.view.MotionEvent.PointerProperties properties = new android.view.MotionEvent.PointerProperties(); properties.id=0;properties.toolType=android.view.MotionEvent.TOOL_TYPE_STYLUS;
        android.view.MotionEvent.PointerCoords coordinates = new android.view.MotionEvent.PointerCoords();coordinates.x=x;coordinates.y=y;
        // Robolectric stubs the native mouse cursor position to (0,0). Stylus hover
        // follows the same ViewGroup inverse transform using the event coordinates.
        return android.view.MotionEvent.obtain(4,5,android.view.MotionEvent.ACTION_HOVER_MOVE,1,new android.view.MotionEvent.PointerProperties[]{properties},new android.view.MotionEvent.PointerCoords[]{coordinates},0,0,1,1,1,0,android.view.InputDevice.SOURCE_STYLUS,0);
    }

    private void exercise(String name, int width, int height, float fontScale) throws Exception {
        RuntimeEnvironment.setQualifiers("w" + width + "dp-h" + height + "dp-mdpi");
        RuntimeEnvironment.setFontScale(fontScale);
        new AppSettings(RuntimeEnvironment.getApplication()).preferences.edit().clear().commit();
        ConnectionCoordinator.INSTANCE.disconnect();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class,
            new Intent(RuntimeEnvironment.getApplication(), MainActivity.class).putExtra("manage", true));
        MainActivity activity = controller.create().get();
        // The real launcher resumes, but no DiscoveryClient or media/network session is started.
        ReflectionHelpers.setField(activity, "scanned", true);
        controller.start().resume().visible();
        assertNull(ReflectionHelpers.getField(activity, "discovery"));
        assertNull(ConnectionCoordinator.INSTANCE.current());
        ScrollView scroll = (ScrollView) ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        layout(scroll, width, height);
        save(scroll, name + "-viewport");
        save(scroll.getChildAt(0), name + "-full-page");
        inspectControls(scroll, width);
        assertHeaderVersion(scroll, activity.getString(R.string.app_version));
        Button more = findDescription(scroll, "More options", Button.class); assertNotNull(more);
        Rect menuBounds = new Rect(0, 0, more.getWidth(), more.getHeight()); scroll.offsetDescendantRectToMyCoords(more, menuBounds);
        assertTrue("Overflow target stays within the viewport", menuBounds.left >= 0 && menuBounds.right <= width && more.getHeight() >= 48);
        openMenu(scroll, "About"); AlertDialog about = ShadowAlertDialog.getLatestAlertDialog(); assertTrue(about.isShowing());
        ReflectionHelpers.callInstanceMethod(activity, "showAbout"); assertSame("Repeated About reuses the open dialog", about, ShadowAlertDialog.getLatestAlertDialog());
        View aboutView = about.getWindow().getDecorView(); layout(aboutView, Math.min(width - 32, 600), Math.min(height - 60, 740));
        assertNotNull(findDescription(aboutView, "Tux holding the Meta infinity symbol", android.widget.ImageView.class));
        assertHeaderVersion(aboutView, activity.getString(R.string.app_version)); inspectControls(aboutView, width);
        save(aboutView, name + "-about");
        Button credits = find(aboutView, "Licenses and credits", Button.class); assertNotNull(credits);
        View parent = credits; while (!(parent instanceof ScrollView)) parent = (View) parent.getParent();
        ScrollView aboutScroll = (ScrollView) parent; aboutScroll.scrollTo(0, aboutScroll.getChildAt(0).getHeight());
        assertTrue("About links remain reachable", credits.getBottom() <= aboutScroll.getScrollY() + aboutScroll.getHeight());
        save(aboutView, name + "-about-bottom");
        find(aboutView, "GitHub", Button.class).performClick();
        assertEquals(UpdateManifest.REPOSITORY, Shadows.shadowOf(activity).getNextStartedActivity().getData().toString());
        credits.performClick(); assertEquals(UpdateManifest.REPOSITORY + "/blob/main/THIRD-PARTY-NOTICES.md", Shadows.shadowOf(activity).getNextStartedActivity().getData().toString());
        about.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(about.isShowing()); assertNull(ReflectionHelpers.getField(activity, "aboutDialog"));
        more.performClick(); android.widget.PopupMenu dismissed = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu();
        more.performClick(); assertSame("Repeated overflow reuses the open menu", dismissed, org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu());
        dismissed.dismiss(); assertNull(ReflectionHelpers.getField(activity, "overflowMenu"));
        openMenu(scroll, "About"); about = ShadowAlertDialog.getLatestAlertDialog(); about.cancel(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull("Back/cancel releases About state", ReflectionHelpers.getField(activity, "aboutDialog"));
        assertNull(ConnectionCoordinator.INSTANCE.current()); assertNull(ReflectionHelpers.getField(activity, "discovery"));
        scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        assertTrue("Last launcher section is reachable", find(scroll, "Input diagnostics", Button.class).getLocalVisibleRect(new Rect()));
        save(scroll, name + "-bottom"); scroll.scrollTo(0, 0);

        Button viewOnly = find(scroll, "View only", Button.class);
        assertNotNull(viewOnly); assertTrue(viewOnly.performClick());
        assertEquals("View only", new AppSettings(activity).inputOptions().presetLabel());
        assertTrue(viewOnly.isSelected());
        assertFalse(((CompoundButton) ReflectionHelpers.getField(activity, "keyboardInput")).isChecked());
        Button keyboard = find(scroll, "Keyboard only", Button.class); keyboard.performClick();
        assertEquals("Keyboard only", new AppSettings(activity).inputOptions().presetLabel());
        assertTrue(keyboard.isSelected()); assertFalse(viewOnly.isSelected());
        find(scroll, "Full remote", Button.class).performClick();
        assertEquals("Full remote", new AppSettings(activity).inputOptions().presetLabel());

        if (name.equals("wide")) {
            android.content.res.Configuration configuration = new android.content.res.Configuration(activity.getResources().getConfiguration());
            configuration.screenWidthDp = 480; activity.onConfigurationChanged(configuration);
            layout(scroll, 480, height); inspectControls(scroll, 480); save(scroll, "wide-resized-narrow");
            configuration.screenWidthDp = width; activity.onConfigurationChanged(configuration);
            layout(scroll, width, height); inspectControls(scroll, width); save(scroll, "wide-resized-back");
            assertEquals("Full remote", new AppSettings(activity).inputOptions().presetLabel());
        }
        Button pointerDetails = find(scroll, "Pointer device rules", Button.class); assertNotNull(pointerDetails);
        pointerDetails.performClick(); layout(scroll, width, height); inspectControls(scroll, width);
        assertTrue(find(scroll, "Choose allowed pointer devices", Button.class).isShown());
        find(scroll, "Choose allowed pointer devices", Button.class).performClick();
        AlertDialog devices = ShadowAlertDialog.getLatestAlertDialog(); assertTrue(devices.isShowing());
        layout(devices.getWindow().getDecorView(), Math.min(width - 32, 600), 540);
        save(devices.getWindow().getDecorView(), name + "-devices-dialog");
        devices.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse(devices.isShowing());

        ((EditText) ReflectionHelpers.getField(activity, "host")).setText("192.0.2.10");
        find(scroll, "Forget", Button.class).performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog(); assertTrue(dialog.isShowing());
        View decor = dialog.getWindow().getDecorView(); layout(decor, Math.min(width - 32, 600), 460);
        save(decor, name + "-forget-dialog");
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse(dialog.isShowing());
        assertNull(ConnectionCoordinator.INSTANCE.current());

        find(scroll, "Input diagnostics", Button.class).performClick();
        find(scroll, "Inspect / reset metadata", Button.class).performClick();
        AlertDialog metadata = ShadowAlertDialog.getLatestAlertDialog(); assertTrue(metadata.isShowing());
        layout(metadata.getWindow().getDecorView(), Math.min(width - 32, 640), 600);
        save(metadata.getWindow().getDecorView(), name + "-metadata-dialog");
        metadata.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); assertTrue(metadata.isShowing());
        metadata.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse(metadata.isShowing());
        assertNull(ReflectionHelpers.getField(activity, "diagnosticsDialog"));
        assertNull(ReflectionHelpers.getField(activity, "discovery"));
        controller.pause().stop().destroy();
        System.out.println("Rendered real Android Views: " + name + " " + width + "x" + height + " font=" + fontScale);
    }
    private void inspectControls(View view, int width) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof Button) {
            assertTrue("Small target: " + ((Button) view).getText(), view.getHeight() >= 48);
            assertTrue("Control wider than viewport: " + ((Button) view).getText(), view.getWidth() <= width);
            TextView text = (TextView) view;
            if (text.getLayout() != null) assertTrue("Vertically clipped button: " + text.getText(),
                text.getLayout().getHeight() + text.getCompoundPaddingTop() + text.getCompoundPaddingBottom() <= text.getHeight());
        }
        if (view instanceof LinearLayout && view.getClass().getSimpleName().equals("AdaptiveActions")) {
            LinearLayout group = (LinearLayout) view;
            View previous = null;
            for (int i=0; i<group.getChildCount(); i++) {
                View child = group.getChildAt(i); if (child.getVisibility() != View.VISIBLE) continue;
                if (previous != null) assertTrue("Missing adaptive action gap", group.getOrientation() == LinearLayout.VERTICAL
                    ? child.getTop() - previous.getBottom() >= 8 : child.getLeft() - previous.getRight() >= 8);
                previous = child;
            }
        }
        if (view instanceof ViewGroup) for (int i=0; i<((ViewGroup)view).getChildCount(); i++) inspectControls(((ViewGroup)view).getChildAt(i), width);
    }
    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        if (view.isLayoutRequested()) {
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, width, height);
        }
    }
    private static void save(View view, String name) throws Exception {
        assertTrue("Nonzero render size", view.getWidth() > 0 && view.getHeight() > 0);
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap); canvas.drawColor(QuestUi.BACKGROUND); view.draw(canvas);
        File file = new File(System.getProperty("metuxa.ui.qa.output"), name + ".png");
        try (FileOutputStream out = new FileOutputStream(file)) { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        bitmap.recycle();
    }
    private static <T extends TextView> T find(View view, String text, Class<T> type) {
        if (type.isInstance(view) && text.contentEquals(((TextView)view).getText())) return type.cast(view);
        if (view instanceof ViewGroup) for (int i=0; i<((ViewGroup)view).getChildCount(); i++) {
            T result = find(((ViewGroup)view).getChildAt(i), text, type); if (result != null) return result;
        }
        return null;
    }
}
