package com.example.expensemate.assistant;

import android.Manifest;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;

import com.example.expensemate.BuildConfig;
import com.example.expensemate.R;
import com.example.expensemate.ui.common.AppLock;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Turns Claude access on and off while it is being tried out. The real one will be part of Settings. */
public class LinkActivity extends AppCompatActivity {
    private interface Step {
        /** @return what to show, or null to show whether access is on */
        String run() throws Exception;
    }

    private static final long LOOK_EVERY_MS = 2_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private LinkState link;
    private EditText url;
    private TextView status;
    private Button code;
    private Button check;
    private Button off;
    private LinearLayout decision;
    private TextView question;
    /** The link the user is being asked about, or null. */
    private JSONObject asking;
    private boolean busy;
    private ActivityResultLauncher<String> notifications;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The code gives access to whoever types it
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        link = new LinkState(this);
        notifications = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted) {
                getCode();
            } else {
                status.setText(R.string.link_needs_notifications);
            }
        });

        int space = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(space, space, space, space);
        TextView explain = new TextView(this);
        explain.setText(R.string.link_explain);
        column.addView(explain);
        url = new EditText(this);
        url.setHint(R.string.link_url);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(link.url() != null ? link.url() : BuildConfig.RELAY_URL);
        column.addView(url);
        decision = new LinearLayout(this);
        decision.setOrientation(LinearLayout.VERTICAL);
        question = new TextView(this);
        question.setTextSize(18);
        question.setPadding(0, space, 0, 0);
        decision.addView(question);
        button(decision, R.string.link_allow, () -> confirmAllow());
        button(decision, R.string.link_refuse, () -> decide(asking, false));
        column.addView(decision);
        ask(null);
        code = button(column, R.string.link_code_button, () -> getCode());
        check = button(column, R.string.link_check, () -> RequestWorker.start(this));
        off = button(column, R.string.link_off, () -> turnOff());
        status = new TextView(this);
        status.setTextSize(18);
        status.setTextIsSelectable(true);
        status.setPadding(0, space, 0, 0);
        column.addView(status);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        setContentView(scroll);
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        render(null);
    }

    @Override
    protected void onStart() {
        super.onStart();
        AppLock.onShown(this);
        handler.post(this::lookForLink);
    }

    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacksAndMessages(null);
        AppLock.onHidden(this);
    }

    @Override
    protected void onDestroy() {
        background.shutdown();
        super.onDestroy();
    }

    private Button button(LinearLayout column, int label, Runnable onClick) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(v -> onClick.run());
        column.addView(button);
        return button;
    }

    private void getCode() {
        String address = RelayClient.cleanUrl(url.getText().toString());
        if (address == null) {
            status.setText(R.string.link_bad_url);
            return;
        }
        if (!RequestWorker.canNotify(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS);
            } else {
                status.setText(R.string.link_needs_notifications);
            }
            return;
        }
        run(() -> {
            if (link.credential() == null) {
                link.registered(address, RelayClient.register(address));
            }
            RelayClient relay = new RelayClient(link.url(), link.credential());
            if (hasPush()) {
                relay.setPushToken(Tasks.await(FirebaseMessaging.getInstance().getToken(), 20, TimeUnit.SECONDS));
            }
            String linkCode = relay.linkCode();
            return getString(R.string.link_code, link.url(), linkCode.substring(0, 4) + " " + linkCode.substring(4));
        });
    }

    /** Keeps asking the relay, while this screen is open, whether someone has typed the code. */
    private void lookForLink() {
        if (busy || link.credential() == null) {
            handler.postDelayed(this::lookForLink, LOOK_EVERY_MS);
            return;
        }
        RelayClient relay = new RelayClient(link.url(), link.credential());
        background.execute(() -> {
            JSONObject found;
            try {
                found = relay.linkRequest();
            } catch (Exception e) {
                // Offline, or unlinked meanwhile. The next look may do better
                found = null;
            }
            JSONObject request = found;
            runOnUiThread(() -> {
                if (!busy) {
                    ask(request);
                }
                if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                    handler.postDelayed(this::lookForLink, LOOK_EVERY_MS);
                }
            });
        });
    }

    private void ask(JSONObject request) {
        asking = request;
        decision.setVisibility(request == null ? View.GONE : View.VISIBLE);
        if (request != null) {
            question.setText(getString(R.string.link_question, request.optString("app"), request.optString("host"),
                    request.optString("number")));
        }
    }

    // Even with the app lock off: an unlocked phone left on a table should not be enough to give access away
    private void confirmAllow() {
        JSONObject request = asking;
        if (AppLock.isAvailable(this)) {
            AppLock.confirm(this, getString(R.string.link_confirm), () -> decide(request, true));
        } else {
            decide(request, true);
        }
    }

    private void decide(JSONObject request, boolean allow) {
        if (request == null) {
            return;
        }
        ask(null);
        run(() -> {
            if (!new RelayClient(link.url(), link.credential()).decideLink(request.getString("id"), allow)) {
                return getString(R.string.link_ended);
            }
            if (!allow) {
                return getString(R.string.link_refused);
            }
            link.turnOn();
            return getString(R.string.link_allowed);
        });
    }

    private void turnOff() {
        ask(null);
        // Here first, so access ends even when the relay cannot be reached
        link.turnOff();
        run(() -> {
            if (link.credential() != null) {
                try {
                    new RelayClient(link.url(), link.credential()).unlink();
                } catch (Exception e) {
                    return getString(R.string.link_off_failed, reason(e));
                }
            }
            link.forget();
            return null;
        });
    }

    private void run(Step step) {
        status.setText(R.string.link_working);
        setBusy(true);
        background.execute(() -> {
            String message;
            try {
                message = step.run();
            } catch (Exception e) {
                message = getString(R.string.link_failed, reason(e));
            }
            String shown = message;
            runOnUiThread(() -> render(shown));
        });
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        code.setEnabled(!busy);
        check.setEnabled(!busy && link.isOn());
        off.setEnabled(!busy && link.credential() != null);
        // A linked phone belongs to one relay; unlink to move to another
        url.setEnabled(!busy && link.credential() == null);
    }

    private void render(String message) {
        setBusy(false);
        status.setText(message != null ? message : !link.isOn() ? getString(R.string.link_state_off)
                : getString(R.string.link_state_on,
                        getString(hasPush() ? R.string.link_push_ready : R.string.link_push_missing)));
    }

    private boolean hasPush() {
        return !FirebaseApp.getApps(this).isEmpty();
    }

    private static String reason(Exception e) {
        return e instanceof RelayClient.HttpException ? e.getMessage() : e.getClass().getSimpleName();
    }
}
