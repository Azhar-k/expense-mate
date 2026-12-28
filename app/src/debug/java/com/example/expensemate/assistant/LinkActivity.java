package com.example.expensemate.assistant;

import android.Manifest;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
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

import com.example.expensemate.BuildConfig;
import com.example.expensemate.R;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Turns Claude access on and off while it is being tried out. The real one will be part of Settings. */
public class LinkActivity extends AppCompatActivity {
    private interface Step {
        /** @return what to show, or null to show whether access is on */
        String run() throws Exception;
    }

    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private LinkState link;
    private EditText url;
    private TextView status;
    private Button code;
    private Button check;
    private Button off;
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
            link.turnOn();
            return getString(R.string.link_code, link.url(), linkCode.substring(0, 4) + " " + linkCode.substring(4));
        });
    }

    private void turnOff() {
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
