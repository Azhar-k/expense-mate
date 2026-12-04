package com.example.expensemate.ui.settings;

import android.content.Context;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.expensemate.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Shows res/raw/privacy_policy.html, the same file that is published for Google Play. */
public final class PrivacyPolicy {
    private PrivacyPolicy() {
    }

    public static void show(Context context) {
        show(context, null);
    }

    /** Shows the policy, then runs {@code onClosed} however it is closed. */
    public static void show(Context context, @Nullable Runnable onClosed) {
        TextView text = new TextView(context);
        int padding = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24,
                context.getResources().getDisplayMetrics());
        text.setPadding(padding, padding / 2, padding, 0);
        text.setText(Html.fromHtml(body(read(context)), Html.FROM_HTML_MODE_COMPACT));
        text.setMovementMethod(LinkMovementMethod.getInstance());
        text.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(text);
        new MaterialAlertDialogBuilder(context)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(dialog -> {
                    if (onClosed != null) {
                        onClosed.run();
                    }
                })
                .show();
    }

    // The page's <body>, so the comment and <title> in <head> are not shown as text
    static String body(String html) {
        int start = html.indexOf("<body>");
        int end = html.lastIndexOf("</body>");
        return start >= 0 && end > start ? html.substring(start + "<body>".length(), end) : html;
    }

    private static String read(Context context) {
        try (InputStream in = context.getResources().openRawResource(R.raw.privacy_policy)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) > 0) {
                out.write(buffer, 0, count);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "";
        }
    }
}
