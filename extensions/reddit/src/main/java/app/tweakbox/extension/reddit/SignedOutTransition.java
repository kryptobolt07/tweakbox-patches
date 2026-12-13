package app.tweakbox.extension.reddit;

import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;

/** Show loading above both post animation layers until the router finishes the swap. */
final class SignedOutTransition implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
    private static final String TAG = "TweakboxPostUI";

    static void trace(String event, View view, boolean replacementActive) {
        Log.d(TAG, event + " view=" + System.identityHashCode(view) + " replacement=" + replacementActive);
    }

    private static WeakReference<SignedOutTransition> pending = new WeakReference<>(null);
    private final View source;
    private ViewGroup host;
    private View destination;
    private View cover;
    private final Runnable timeout = () -> {
        Log.d(TAG, "cover timeout");
        clear();
    };

    SignedOutTransition(View source) {
        this.source = source;
    }

    void show() {
        if (cover != null || !source.isAttachedToWindow()) return;
        View content = source.getRootView().findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        host = (ViewGroup) content;
        cover = new SignedOutPostSkeleton(source.getContext());
        // An overlay is drawn above the router without changing its children or consuming Back.
        host.getOverlay().add(cover);
        fitHost();
        host.addOnLayoutChangeListener(this);
        source.addOnAttachStateChangeListener(this);
        pending = new WeakReference<>(this);
        host.postDelayed(timeout, 1200L);
    }

    private void fitHost() {
        int w = host.getWidth(), h = host.getHeight();
        cover.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        cover.layout(0, 0, w, h);
    }

    static void onReplacementAttached(View outgoing, View incoming) {
        SignedOutTransition transition = pending.get();
        if (transition == null || transition.source != outgoing || outgoing == incoming) return;
        pending.clear();
        transition.host.removeCallbacks(transition.timeout);
        // Guard against a stalled transaction leaving the entire content area covered.
        transition.host.postDelayed(transition.timeout, 4000L);
        transition.destination = incoming;
        incoming.addOnAttachStateChangeListener(transition);
        trace("cover waiting for detach", outgoing, true);
    }

    void clear() {
        if (cover == null) return;
        trace("cover removed", source, SignedOutSession.isActive());
        if (pending.get() == this) pending.clear();
        if (destination != null) {
            destination.removeOnAttachStateChangeListener(this);
            destination = null;
        }
        host.removeCallbacks(timeout);
        source.removeOnAttachStateChangeListener(this);
        host.removeOnLayoutChangeListener(this);
        host.getOverlay().remove(cover);
        cover = null;
    }

    @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                         int oldL, int oldT, int oldR, int oldB) {
        if (cover != null) fitHost();
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { clear(); }
}
