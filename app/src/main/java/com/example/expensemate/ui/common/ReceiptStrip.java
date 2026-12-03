package com.example.expensemate.ui.common;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;

import com.example.expensemate.R;
import com.example.expensemate.data.Receipt;
import com.example.expensemate.databinding.ViewReceiptsBinding;
import com.example.expensemate.util.Receipts;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.imageview.ShapeableImageView;

import java.util.List;
import java.util.function.Consumer;

/**
 * The receipts row of a sheet: thumbnails to open or remove, and Add receipt with a camera, gallery or PDF.
 * Create it while the fragment is created (a field initializer will do), since it registers for results.
 */
public class ReceiptStrip {
    private static final int TILE_DP = 72;

    private final Fragment fragment;
    private final Consumer<Receipt> onImported;
    private final ActivityResultLauncher<Uri> camera;
    private final ActivityResultLauncher<PickVisualMediaRequest> gallery;
    private final ActivityResultLauncher<String[]> pdf;
    private ViewReceiptsBinding view;
    private Consumer<Receipt> onRemove;
    private boolean busy;

    /** @param onImported gets each new receipt, not yet saved, on the main thread */
    public ReceiptStrip(Fragment fragment, Consumer<Receipt> onImported) {
        this.fragment = fragment;
        this.onImported = onImported;
        camera = fragment.registerForActivityResult(new ActivityResultContracts.TakePicture(), saved -> {
            if (Boolean.TRUE.equals(saved) && fragment.getContext() != null) {
                bring(Receipts.cameraTarget(fragment.requireContext()), Receipt.JPEG);
            }
        });
        gallery = fragment.registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri != null) {
                bring(uri, "image/*");
            }
        });
        pdf = fragment.registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri != null) {
                bring(uri, Receipt.PDF);
            }
        });
    }

    /** @param onRemove gets a receipt the person chose to remove, after they confirm */
    public void bind(ViewReceiptsBinding view, Consumer<Receipt> onRemove) {
        this.view = view;
        this.onRemove = onRemove;
        view.btnAddReceipt.setOnClickListener(v -> choose());
        setBusy(busy);
    }

    public void unbind() {
        view = null;
    }

    public void setVisible(boolean visible) {
        if (view != null) {
            view.receiptsSection.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void choose() {
        Context context = fragment.requireContext();
        new MaterialAlertDialogBuilder(context)
                .setTitle("Add a receipt")
                .setItems(new String[] { "Take a photo", "Choose an image", "Choose a PDF" }, (dialog, which) -> {
                    try {
                        if (which == 0) {
                            camera.launch(Receipts.cameraTarget(context));
                        } else if (which == 1) {
                            gallery.launch(new PickVisualMediaRequest.Builder()
                                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                    .build());
                        } else {
                            pdf.launch(new String[] { Receipt.PDF });
                        }
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(context, which == 0 ? "No camera app found" : "No app here can pick files",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void bring(Uri uri, String typeHint) {
        Context app = fragment.requireContext().getApplicationContext();
        setBusy(true);
        Receipts.background(() -> Receipts.importUri(app, uri, typeHint), receipt -> {
            setBusy(false);
            onImported.accept(receipt);
        }, error -> {
            setBusy(false);
            Toast.makeText(app, error.getMessage() != null ? error.getMessage() : "Could not add that receipt",
                    Toast.LENGTH_LONG).show();
        });
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        if (view != null) {
            view.btnAddReceipt.setEnabled(!busy);
            view.btnAddReceipt.setText(busy ? "Adding…" : "Add receipt");
        }
    }

    public void show(List<Receipt> receipts) {
        if (view == null) {
            return;
        }
        LinearLayout list = view.receiptList;
        list.removeAllViews();
        view.receiptScroll.setVisibility(receipts.isEmpty() ? View.GONE : View.VISIBLE);
        view.tvReceipts.setText(receipts.isEmpty() ? "Receipts" : "Receipts (" + receipts.size() + ")");
        for (Receipt receipt : receipts) {
            list.addView(tile(receipt));
        }
    }

    private View tile(Receipt receipt) {
        Context context = fragment.requireContext();
        int size = dp(context, TILE_DP);

        FrameLayout tile = new FrameLayout(context);
        LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(size, size);
        tileParams.setMarginEnd(dp(context, 8));
        tile.setLayoutParams(tileParams);

        ShapeableImageView image = new ShapeableImageView(context);
        image.setLayoutParams(new FrameLayout.LayoutParams(size, size));
        image.setShapeAppearanceModel(image.getShapeAppearanceModel().toBuilder()
                .setAllCornerSizes(dp(context, 10)).build());
        image.setBackgroundColor(context.getColor(R.color.surface_variant));
        // Receipts are mostly white, like the sheet behind them
        image.setStrokeColor(ColorStateList.valueOf(context.getColor(R.color.outline)));
        image.setStrokeWidth(dp(context, 1));
        int inset = dp(context, 1) / 2;
        image.setPadding(inset, inset, inset, inset);
        image.setScaleType(ImageView.ScaleType.CENTER);
        image.setImageResource(R.drawable.ic_document);
        image.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.on_surface_variant)));
        String name = receipt.getDisplayName() != null ? receipt.getDisplayName()
                : receipt.isPdf() ? "PDF" : "photo";
        image.setContentDescription("Open receipt, " + name);
        image.setOnClickListener(v -> Receipts.open(context, receipt));
        tile.addView(image);

        ImageView remove = new ImageView(context);
        int removeSize = dp(context, 24);
        FrameLayout.LayoutParams removeParams = new FrameLayout.LayoutParams(removeSize, removeSize,
                Gravity.TOP | Gravity.END);
        removeParams.setMargins(0, dp(context, 4), dp(context, 4), 0);
        remove.setLayoutParams(removeParams);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0x99000000);
        remove.setBackground(circle);
        int pad = dp(context, 4);
        remove.setPadding(pad, pad, pad, pad);
        remove.setImageResource(R.drawable.ic_close);
        remove.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
        remove.setContentDescription("Remove receipt, " + name);
        remove.setOnClickListener(v -> new MaterialAlertDialogBuilder(context)
                .setTitle("Remove this receipt?")
                .setMessage("The file is deleted from this phone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (dialog, which) -> onRemove.accept(receipt))
                .show());
        tile.addView(remove);

        if (receipt.isPdf()) {
            TextView badge = new TextView(context);
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START);
            badgeParams.setMargins(dp(context, 4), 0, 0, dp(context, 4));
            badge.setLayoutParams(badgeParams);
            badge.setText("PDF");
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            badge.setTypeface(badge.getTypeface(), android.graphics.Typeface.BOLD);
            badge.setTextColor(0xFFFFFFFF);
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(context, 4));
            pill.setColor(context.getColor(R.color.alert));
            badge.setBackground(pill);
            badge.setPadding(dp(context, 4), dp(context, 1), dp(context, 4), dp(context, 1));
            badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(badge);
        }

        Context app = context.getApplicationContext();
        Receipts.background(() -> Receipts.thumbnail(app, receipt, size), bitmap -> {
            if (bitmap != null) {
                image.setImageTintList(null);
                // A page shows whole, since its heading is at the top; a photo fills the tile
                image.setScaleType(receipt.isPdf() ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                image.setImageBitmap(bitmap);
            }
        }, error -> {
        });
        return tile;
    }

    private static int dp(Context context, int dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                context.getResources().getDisplayMetrics()));
    }
}
