package com.example.expensemate.ui.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import com.example.expensemate.R;

/**
 * Locks the app behind the phone's own screen lock: fingerprint, face, PIN, pattern or password.
 * The app has no PIN of its own, so there is nothing new to remember or to lose. Once unlocked it stays
 * unlocked until it has been out of sight for {@link #GRACE_MS}, so a quick trip to the camera for a
 * receipt does not ask again.
 */
public final class AppLock {
    static final long GRACE_MS = 30_000;
    private static final String PREFS = "app_lock";
    private static final String KEY_ON = "on";
    // Weak biometrics plus the screen lock is the one mix Android 10 and later all allow
    private static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    // For the whole process: the app is one activity, but it is recreated on rotation and theme changes
    private static boolean unlocked;
    private static long hiddenAt = -1;
    private static boolean prompting;

    private AppLock() {
    }

    public static boolean isOn(Context context) {
        return prefs(context).getBoolean(KEY_ON, false);
    }

    public static void setOn(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply();
        // Turning it on happens just after unlocking, so it should not ask again straight away
        unlocked = true;
    }

    /** Whether the phone has a screen lock this can use. */
    public static boolean isAvailable(Context context) {
        return BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS;
    }

    /** Call from the activity's onStop. */
    public static void onHidden(FragmentActivity activity) {
        if (!activity.isChangingConfigurations()) {
            hiddenAt = SystemClock.elapsedRealtime();
        }
    }

    /** Call from the activity's onStart: covers the screen and asks to unlock when it is due. */
    public static void onShown(FragmentActivity activity) {
        hideFromRecents(activity);
        if (!isOn(activity)) {
            removeCover(activity);
            return;
        }
        if (hiddenAt >= 0 && SystemClock.elapsedRealtime() - hiddenAt > GRACE_MS) {
            unlocked = false;
        }
        hiddenAt = -1;
        if (unlocked) {
            removeCover(activity);
            return;
        }
        showCover(activity);
        if (!prompting) {
            unlock(activity);
        }
    }

    /** Asks for the screen lock, then runs {@code onSuccess}. Used by Settings to turn the lock on or off. */
    public static void confirm(FragmentActivity activity, CharSequence title, Runnable onSuccess) {
        prompt(activity, title, onSuccess);
    }

    private static void unlock(FragmentActivity activity) {
        prompt(activity, activity.getString(R.string.lock_prompt_title), () -> {
            unlocked = true;
            removeCover(activity);
        });
    }

    private static void prompt(FragmentActivity activity, CharSequence title, Runnable onSuccess) {
        prompting = true;
        BiometricPrompt prompt = new BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        prompting = false;
                        onSuccess.run();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        // Cancelled or locked out; the cover's Unlock button tries again
                        prompting = false;
                    }
                });
        prompt.authenticate(new BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build());
    }

    private static void showCover(FragmentActivity activity) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content.findViewById(R.id.app_lock_cover) != null) {
            return;
        }
        View cover = LayoutInflater.from(activity).inflate(R.layout.view_app_lock, content, false);
        cover.findViewById(R.id.btnUnlock).setOnClickListener(v -> {
            if (!prompting) {
                unlock(activity);
            }
        });
        content.addView(cover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static void removeCover(FragmentActivity activity) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        View cover = content.findViewById(R.id.app_lock_cover);
        if (cover != null) {
            content.removeView(cover);
        }
    }

    // The task switcher would otherwise show a snapshot of the last screen while the app is locked
    private static void hideFromRecents(FragmentActivity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(!isOn(activity));
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
