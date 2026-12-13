package com.example.expensemate;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;

import com.example.expensemate.data.LoanSummary;
import com.example.expensemate.service.RcsNotificationListenerService;
import com.example.expensemate.service.MmsChangeJob;
import com.example.expensemate.service.BillReminderScheduler;
import com.example.expensemate.ui.common.AppLock;
import com.example.expensemate.ui.common.AppTheme;
import com.example.expensemate.ui.common.TabOrder;
import com.example.expensemate.ui.patterns.PatternsFragment;
import com.example.expensemate.ui.sms.MessagePaste;
import com.example.expensemate.ui.settings.PrivacyPolicy;
import com.example.expensemate.util.CrashLog;
import com.example.expensemate.util.CurrencyTotals;
import com.example.expensemate.util.Receipts;
import com.example.expensemate.viewmodel.LoanViewModel;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.navigation.NavigationView;

public class MainActivity extends AppCompatActivity {
    /** Set on the intent a bill reminder opens, so the app shows Bills. */
    public static final String EXTRA_OPEN_BILLS = "open_bills";
    /** Higher than any screen's own toolbar items, so Settings sits rightmost. */
    private static final int SETTINGS_ORDER = 1000;

    private static final int SMS_PERMISSION_REQUEST_CODE = 123;
    private static final String PREFS = "main_activity";
    private static final String PREF_NOTIFICATION_ACCESS_ASKED = "notification_access_asked";
    private static final String PREF_SMS_EXPLAINED = "sms_explained";

    private BottomNavigationView bottomNavView;
    private NavController navController;
    private DrawerLayout drawerLayout;
    private AppBarConfiguration appBarConfiguration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppTheme.apply(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        navController = navHostFragment.getNavController();
        bottomNavView = findViewById(R.id.nav_view);
        TabOrder.BOTTOM.apply(this, bottomNavView.getMenu());
        NavigationUI.setupWithNavController(bottomNavView, navController);

        drawerLayout = findViewById(R.id.drawer_layout);
        appBarConfiguration = new AppBarConfiguration.Builder(
                R.id.navigation_home, R.id.navigation_activity, R.id.navigation_bills, R.id.navigation_money)
                .setOpenableLayout(drawerLayout)
                .build();
        NavigationUI.setupActionBarWithNavController(this, navController, appBarConfiguration);
        setUpDrawer();

        // Tabs and the drawer are for the four main screens; anything deeper gets a back arrow instead
        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            int id = destination.getId();
            boolean topLevel = id == R.id.navigation_home || id == R.id.navigation_activity
                    || id == R.id.navigation_bills || id == R.id.navigation_money;
            bottomNavView.setVisibility(topLevel ? View.VISIBLE : View.GONE);
            drawerLayout.setDrawerLockMode(topLevel ? DrawerLayout.LOCK_MODE_UNLOCKED
                    : DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            invalidateOptionsMenu(); // Settings hides on its own screen
        });

        applySystemBarInsets();
        BillReminderScheduler.sync(getApplicationContext());
        if (savedInstanceState == null) {
            Context app = getApplicationContext();
            Receipts.background(() -> Receipts.cleanUp(app, AppServices.get(app).receipts()));
            AppServices.get(app).audit().prune();
            openBillsFromReminder(getIntent());
            offerCrashReport();
        }
        if (savedInstanceState == null && openSharedMessage(getIntent())) {
            return; // Sharing a message is not the moment to ask for permissions
        }
        startCaptureSetup();
    }

    @Override
    protected void onStart() {
        super.onStart();
        AppLock.onShown(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        AppLock.onHidden(this);
    }

    // After a crash, asks once whether to share the report; it is only ever sent by the user's own choice
    private void offerCrashReport() {
        String report = CrashLog.pending(this);
        if (report == null) {
            return;
        }
        CrashLog.clear(this);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.crash_title)
                .setMessage(R.string.crash_body)
                .setPositiveButton(R.string.crash_share, (dialog, which) -> {
                    Intent send = new Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_subject))
                            .putExtra(Intent.EXTRA_TEXT, report);
                    startActivity(Intent.createChooser(send, getString(R.string.crash_share)));
                })
                .setNeutralButton(R.string.crash_view, (dialog, which) -> new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.crash_view)
                        .setMessage(report)
                        .setPositiveButton(android.R.string.ok, null)
                        .show())
                .setNegativeButton(R.string.crash_dismiss, null)
                .show();
    }

    /** Puts the bottom tabs in the order saved in Settings. */
    public void applyTabOrder() {
        TabOrder.BOTTOM.apply(this, bottomNavView.getMenu());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        openBillsFromReminder(intent);
        openSharedMessage(intent);
    }

    // Tapping a bill reminder lands on Bills
    private void openBillsFromReminder(Intent intent) {
        if (intent != null && intent.getBooleanExtra(EXTRA_OPEN_BILLS, false)) {
            intent.removeExtra(EXTRA_OPEN_BILLS);
            openTab(R.id.navigation_bills);
        }
    }

    // A message shared from another app is read like a pasted one, and checked before it is added
    private boolean openSharedMessage(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return false;
        }
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        // Handled once, so turning the phone does not read it again
        intent.setAction(null);
        if (text == null || text.toString().trim().isEmpty()) {
            return false;
        }
        MessagePaste.read(this, text.toString());
        return true;
    }

    /** Opens a new pattern with this message as its sample. */
    public void openNewPattern(String sample) {
        Bundle args = new Bundle();
        args.putString(PatternsFragment.ARG_SHARED_TEXT, sample);
        navController.navigate(R.id.navigation_patterns, args);
    }

    // From Android 15 the app draws behind the system bars, so it has to leave room for them
    private void applySystemBarInsets() {
        View statusBarBand = findViewById(R.id.status_bar_band);
        View root = findViewById(R.id.root);
        View drawerHeader = ((NavigationView) findViewById(R.id.drawer_view)).getHeaderView(0);
        int headerTop = drawerHeader.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(drawerLayout, (drawer, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            root.setPadding(bars.left, 0, bars.right, bars.bottom);
            ViewGroup.LayoutParams band = statusBarBand.getLayoutParams();
            band.height = bars.top;
            statusBarBand.setLayoutParams(band);
            // The drawer opens under the status bar too
            drawerHeader.setPadding(drawerHeader.getPaddingLeft(), headerTop + bars.top,
                    drawerHeader.getPaddingRight(), drawerHeader.getPaddingBottom());
            return WindowInsetsCompat.CONSUMED;
        });
    }

    // Drawer screens open on top of the current tab, so back returns to it
    private void setUpDrawer() {
        NavigationView drawerView = findViewById(R.id.drawer_view);
        drawerView.setNavigationItemSelectedListener(item -> {
            drawerLayout.closeDrawer(GravityCompat.START);
            navController.navigate(item.getItemId());
            return false;
        });

        TextView lentAmount = (TextView) drawerView.getMenu().findItem(R.id.navigation_loans).getActionView();
        new ViewModelProvider(this).get(LoanViewModel.class).getLoans().observe(this, loans -> {
            CurrencyTotals outstanding = new CurrencyTotals();
            for (LoanSummary summary : loans) {
                outstanding.add(summary.loan.getCurrency(), summary.outstanding());
            }
            lentAmount.setText(outstanding.isZero() ? "" : outstanding.format(null, null));
        });

        OnBackPressedCallback closeDrawer = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                drawerLayout.closeDrawer(GravityCompat.START);
            }
        };
        getOnBackPressedDispatcher().addCallback(this, closeDrawer);
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(@NonNull View drawerView) {
                closeDrawer.setEnabled(true);
            }

            @Override
            public void onDrawerClosed(@NonNull View drawerView) {
                closeDrawer.setEnabled(false);
            }
        });
    }

    // Settings is on every screen, and its order puts it after each screen's own icons
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        super.onCreateOptionsMenu(menu);
        menu.add(Menu.NONE, R.id.action_settings, SETTINGS_ORDER, "Settings")
                .setIcon(R.drawable.ic_settings)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem settings = menu.findItem(R.id.action_settings);
        NavDestination here = navController.getCurrentDestination();
        if (settings != null) {
            settings.setVisible(here == null || here.getId() != R.id.navigation_settings);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_settings) {
            navController.navigate(R.id.navigation_settings);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onSupportNavigateUp() {
        return NavigationUI.navigateUp(navController, appBarConfiguration) || super.onSupportNavigateUp();
    }

    public void openTab(int tabId) {
        bottomNavView.setSelectedItemId(tabId);
    }

    /** Anchors snackbars above the tabs when they are showing. */
    public View snackbarAnchor() {
        return bottomNavView.getVisibility() == View.VISIBLE ? bottomNavView : null;
    }

    public static boolean hasSmsPermission(Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS)
                == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS)
                        == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isNotificationListenerEnabled(Context context) {
        ComponentName cn = new ComponentName(context, RcsNotificationListenerService.class);
        String flat = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(cn.flattenToString());
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    // On first launch, explain why before the system asks. After that the app does not
    // nag: Settings shows what is off and how to turn it on.
    private void startCaptureSetup() {
        if (hasSmsPermission(this)) {
            MmsChangeJob.start(this, () -> { });
            askForNotificationAccessOnce();
        } else if (!prefs().getBoolean(PREF_SMS_EXPLAINED, false)) {
            prefs().edit().putBoolean(PREF_SMS_EXPLAINED, true).apply();
            askForSmsPermission(this::askForNotificationAccessOnce);
        }
    }

    /**
     * Says what reading SMS is for, what is kept and where it goes, and only then shows Android's prompt.
     * Google Play requires this before every SMS permission request, so nothing else asks directly.
     *
     * @param onDeclined runs when the user says no here, before Android is asked
     */
    public void askForSmsPermission(@Nullable Runnable onDeclined) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sms_disclosure_title)
                .setMessage(R.string.sms_disclosure_body)
                .setCancelable(false)
                .setPositiveButton(R.string.sms_disclosure_allow, (dialog, which) -> requestSmsPermission())
                .setNegativeButton(R.string.sms_disclosure_decline, (dialog, which) -> {
                    if (onDeclined != null) {
                        onDeclined.run();
                    }
                })
                .setNeutralButton(R.string.privacy_policy_title, (dialog, which) -> {
                    // Reading the policy should not count as an answer, so ask again after it
                    PrivacyPolicy.show(this, () -> askForSmsPermission(onDeclined));
                })
                .show();
    }

    private void requestSmsPermission() {
        ActivityCompat.requestPermissions(this,
                new String[] { Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS },
                SMS_PERMISSION_REQUEST_CODE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
            @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == SMS_PERMISSION_REQUEST_CODE) {
            if (hasSmsPermission(this)) {
                MmsChangeJob.start(this, () -> { });
            }
            askForNotificationAccessOnce();
        }
    }

    private void askForNotificationAccessOnce() {
        if (isNotificationListenerEnabled(this) || prefs().getBoolean(PREF_NOTIFICATION_ACCESS_ASKED, false)) {
            return;
        }
        prefs().edit().putBoolean(PREF_NOTIFICATION_ACCESS_ASKED, true).apply();
        explainNotificationAccess();
    }

    /** Says what notification access is for before sending the user to turn it on. */
    public void explainNotificationAccess() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.rcs_disclosure_title)
                .setMessage(R.string.rcs_disclosure_body)
                .setPositiveButton(R.string.rcs_disclosure_open,
                        (dialog, which) -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
                .setNegativeButton(R.string.sms_disclosure_decline, null)
                .show();
    }
}
