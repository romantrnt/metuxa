package com.metashare.client;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.util.Log;
import android.view.Display;
import android.view.TextureView;

/** GPU-composited video follows the same View transform used for inverse input dispatch. */
final class RemoteSurfaceView extends TextureView implements TextureView.SurfaceTextureListener {
    interface Listener {
        void renderSurfaceAvailable();
        void renderSurfaceSizeChanged();
        void renderSurfaceDestroyed();
    }
    private volatile RenderSurface target;
    private Listener listener;
    private StreamTimings.Cadence textureUpdates;
    private long lastReportNs;
    private volatile long lastTextureUpdateNs = VideoProgress.UNSEEN;
    private volatile boolean windowVisible;
    private volatile long textureObservationSinceNs;

    long textureProgressNs() {
        if (!windowVisible || target == null) return VideoProgress.NOT_OBSERVABLE;
        long last = lastTextureUpdateNs;
        if (last == VideoProgress.UNSEEN &&
                System.nanoTime() - textureObservationSinceNs < VideoProgress.STALE_NS)
            return VideoProgress.NOT_OBSERVABLE; // warm up on a newly shown producer
        return last;
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        boolean visible = visibility == VISIBLE;
        if (visible != windowVisible) {
            textureObservationSinceNs = System.nanoTime();
            lastTextureUpdateNs = VideoProgress.UNSEEN;
        }
        windowVisible = visible;
    }
    RemoteSurfaceView(Context context) { super(context); setOpaque(true); setSurfaceTextureListener(this); }
    void setRenderListener(Listener listener) { this.listener = listener; }
    RenderSurface.Lease acquireSurface() { RenderSurface current = target; return current == null ? null : current.acquire(); }
    void setMonitorRotation(int degrees) {
        // TextureView composites the decoded buffer into this View, unlike a
        // separately composed SurfaceView layer. Android inversely transforms
        // touch/hover into the original video coordinates before input dispatch.
        setRotation(MonitorGeometry.rotation(degrees));
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        RenderSurface previous = target;
        if (previous != null && previous.texture == texture) return;
        textureObservationSinceNs = System.nanoTime();
        lastTextureUpdateNs = VideoProgress.UNSEEN;
        target = new RenderSurface(texture);
        windowVisible = getWindowVisibility() == VISIBLE;
        textureUpdates = new StreamTimings.Cadence();
        lastReportNs = System.nanoTime();
        if (previous != null) previous.retire();
        if (listener != null) listener.renderSurfaceAvailable();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        if (listener != null) listener.renderSurfaceSizeChanged();
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        RenderSurface previous = target;
        if (previous == null || previous.texture != texture) return false;
        target = null;
        try { if (listener != null) listener.renderSurfaceDestroyed(); }
        finally { previous.retire(); }
        // The final decoder lease releases Surface and SurfaceTexture after codec
        // cleanup. Returning true would let TextureView release them too early.
        return false;
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        RenderSurface current = target;
        if (current == null || current.texture != texture) return;
        long nowNs = System.nanoTime();
        textureUpdates.record(nowNs);
        if (windowVisible) lastTextureUpdateNs = nowNs;
        if (nowNs - lastReportNs < 2_000_000_000L) return;
        lastReportNs = nowNs;
        // A TextureView buffer update is not a distinct desktop change. The
        // app display can be virtual; its refresh is not a lens measurement.
        Display display = getDisplay();
        String rate = display != null && display.isValid() ?
                Float.toString(display.getRefreshRate()) : "-";
        Log.i("MetuxaPanel", "android_display_hz=" + rate + " texture=" + textureUpdates.summary());
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
