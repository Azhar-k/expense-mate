package com.example.expensemate.util;

import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.util.Log;
import android.util.LruCache;
import android.util.Size;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.example.expensemate.data.AppDatabase;
import com.example.expensemate.data.Receipt;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Receipt files: photos are shrunk to {@value #MAX_SIDE}px JPEGs as they come in, PDFs are copied as they are.
 * Files live in {@link #dir}; a {@link Receipt} row names each one.
 */
public final class Receipts {
    private static final String TAG = "Receipts";
    public static final int MAX_SIDE = 1600;
    private static final int JPEG_QUALITY = 80;
    public static final long MAX_PDF_BYTES = 10L * 1024 * 1024;
    // A file with no row yet may belong to a form that is still open
    private static final long ORPHAN_FILE_AGE_MS = 60L * 60 * 1000;
    /** The names this app gives files. A backup entry with any other name is not unpacked. */
    private static final Pattern OWN_NAME = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|pdf)");
    private static final String DIR = "receipts";

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> THUMBNAILS = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private Receipts() {
    }

    public static File dir(Context context) {
        File dir = new File(context.getFilesDir(), DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            Log.e(TAG, "Could not create " + dir);
        }
        return dir;
    }

    public static File file(Context context, Receipt receipt) {
        return new File(dir(context), receipt.getFileName());
    }

    public static boolean isOwnName(String name) {
        return name != null && OWN_NAME.matcher(name).matches();
    }

    /****************************************************************************************************/
    // Bringing files in

    /**
     * Copies what the person picked into a new receipt file. The row is not saved; the caller links it to
     * a transaction. Blocks. Throws with a message fit for the person when the file cannot be used.
     */
    public static Receipt importUri(Context context, Uri uri, @Nullable String typeHint) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        String type = resolver.getType(uri);
        if (type == null) {
            type = typeHint;
        }
        boolean pdf = Receipt.PDF.equals(type);
        if (!pdf && (type == null || !type.startsWith("image/"))) {
            throw new IOException("Only photos and PDFs can be kept as receipts");
        }
        File out = new File(dir(context), UUID.randomUUID() + (pdf ? ".pdf" : ".jpg"));
        try {
            if (pdf) {
                copyPdf(resolver, uri, out);
            } else {
                writeImage(resolver, uri, out);
            }
        } catch (IOException | RuntimeException e) {
            out.delete();
            if (e instanceof IOException && e.getMessage() != null && e.getMessage().startsWith("PDFs ")) {
                throw (IOException) e;
            }
            Log.e(TAG, "Could not read " + uri, e);
            throw new IOException(pdf ? "Could not read that PDF" : "Could not read that image", e);
        }
        Receipt receipt = new Receipt();
        receipt.setFileName(out.getName());
        receipt.setDisplayName(displayName(resolver, uri));
        receipt.setMimeType(pdf ? Receipt.PDF : Receipt.JPEG);
        receipt.setSize(out.length());
        receipt.setAddedAt(System.currentTimeMillis());
        return receipt;
    }

    private static void writeImage(ContentResolver resolver, Uri uri, File out) throws IOException {
        // ImageDecoder turns the photo the way the camera held it, and decodes HEIC as well as JPEG and PNG
        Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
            Size size = scaled(info.getSize(), MAX_SIDE);
            if (size != null) {
                decoder.setTargetSize(size.getWidth(), size.getHeight());
            }
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        if (bitmap.hasAlpha()) {
            // JPEG has no transparency; without this, see-through parts of a screenshot turn black
            Bitmap flat = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(flat);
            canvas.drawColor(Color.WHITE);
            canvas.drawBitmap(bitmap, 0, 0, null);
            bitmap.recycle();
            bitmap = flat;
        }
        try (OutputStream stream = new FileOutputStream(out)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                throw new IOException("JPEG encoding failed");
            }
        } finally {
            bitmap.recycle();
        }
    }

    private static void copyPdf(ContentResolver resolver, Uri uri, File out) throws IOException {
        try (InputStream in = resolver.openInputStream(uri); OutputStream stream = new FileOutputStream(out)) {
            if (in == null) {
                throw new IOException("No stream for " + uri);
            }
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            for (int read; (read = in.read(buffer)) != -1; ) {
                total += read;
                if (total > MAX_PDF_BYTES) {
                    throw new IOException("PDFs over " + MAX_PDF_BYTES / (1024 * 1024) + " MB are too big to keep");
                }
                stream.write(buffer, 0, read);
            }
        }
    }

    /** The size that fits within {@code max} on its longer side, or null if it already does. */
    @Nullable
    public static Size scaled(Size size, int max) {
        int longest = Math.max(size.getWidth(), size.getHeight());
        if (longest <= max) {
            return null;
        }
        float scale = max / (float) longest;
        return new Size(Math.max(1, Math.round(size.getWidth() * scale)),
                Math.max(1, Math.round(size.getHeight() * scale)));
    }

    @Nullable
    private static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "No name for " + uri, e);
        }
        return null;
    }

    /** Where the camera writes a photo before it is shrunk into a receipt. */
    public static Uri cameraTarget(Context context) {
        File dir = new File(context.getCacheDir(), "camera");
        dir.mkdirs();
        return uriFor(context, new File(dir, "photo.jpg"));
    }

    private static Uri uriFor(Context context, File file) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".files", file);
    }

    /****************************************************************************************************/
    // Showing and opening

    /** A small picture of the receipt, or null if it cannot be drawn. Blocks; results are cached. */
    @Nullable
    public static Bitmap thumbnail(Context context, Receipt receipt, int px) {
        String key = receipt.getFileName() + "@" + px;
        Bitmap cached = THUMBNAILS.get(key);
        if (cached != null) {
            return cached;
        }
        File file = file(context, receipt);
        Bitmap bitmap = null;
        try {
            bitmap = receipt.isPdf() ? pdfThumbnail(file, px) : ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(file), (decoder, info, source) -> {
                        Size size = scaled(info.getSize(), px);
                        if (size != null) {
                            decoder.setTargetSize(size.getWidth(), size.getHeight());
                        }
                    });
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "No thumbnail for " + file, e);
        }
        if (bitmap != null) {
            THUMBNAILS.put(key, bitmap);
        }
        return bitmap;
    }

    private static Bitmap pdfThumbnail(File file, int px) throws IOException {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer renderer = new PdfRenderer(fd)) {
            if (renderer.getPageCount() == 0) {
                return null;
            }
            try (PdfRenderer.Page page = renderer.openPage(0)) {
                Size size = scaled(new Size(page.getWidth(), page.getHeight()), px);
                if (size == null) {
                    size = new Size(page.getWidth(), page.getHeight());
                }
                Bitmap bitmap = Bitmap.createBitmap(size.getWidth(), size.getHeight(), Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return bitmap;
            }
        }
    }

    /** Opens the receipt in whatever app views photos or PDFs. */
    public static void open(Context context, Receipt receipt) {
        File file = file(context, receipt);
        if (!file.exists()) {
            Toast.makeText(context, "This receipt's file is missing", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uriFor(context, file), receipt.getMimeType())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, receipt.isPdf() ? "No app here can open PDFs" : "No app here can show photos",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /****************************************************************************************************/
    // Saving and removing

    /** Links receipts that are not saved yet to a transaction. Blocks. */
    public static void attach(AppDatabase database, long transactionId, List<Receipt> receipts) {
        database.runInTransaction(() -> {
            for (Receipt receipt : receipts) {
                receipt.setId(0);
                receipt.setTransactionId(transactionId);
                receipt.setId(database.receiptDao().insert(receipt));
            }
        });
    }

    /** Deletes the row and its file. Blocks. */
    public static void remove(Context context, AppDatabase database, Receipt receipt) {
        if (receipt.getId() != 0) {
            database.receiptDao().delete(receipt.getId());
        }
        discard(context, receipt);
    }

    /** Deletes the file of a receipt that was never saved, or whose row is gone. Blocks. */
    public static void discard(Context context, Receipt receipt) {
        if (isOwnName(receipt.getFileName())) {
            file(context, receipt).delete();
        }
    }

    /**
     * Removes receipts whose transaction was deleted, and files that no row names. Run at start, before any
     * form is open, so Undo after a delete and a receipt picked in an open form both keep their files. Blocks.
     */
    public static void cleanUp(Context context, AppDatabase database) {
        for (Receipt orphan : database.receiptDao().getOrphansSync()) {
            remove(context, database, orphan);
        }
        Set<String> named = new HashSet<>(database.receiptDao().getAllFileNamesSync());
        File[] files = dir(context).listFiles();
        long cutoff = System.currentTimeMillis() - ORPHAN_FILE_AGE_MS;
        if (files != null) {
            for (File file : files) {
                if (!named.contains(file.getName()) && file.lastModified() < cutoff) {
                    file.delete();
                }
            }
        }
        File camera = new File(new File(context.getCacheDir(), "camera"), "photo.jpg");
        camera.delete();
    }

    /** After a restore: the receipts folder becomes exactly the files unpacked from the backup. Blocks. */
    public static void replaceAll(Context context, @Nullable File unpacked) throws IOException {
        File dir = dir(context);
        File[] old = dir.listFiles();
        if (old != null) {
            for (File file : old) {
                file.delete();
            }
        }
        THUMBNAILS.evictAll();
        File[] files = unpacked != null ? unpacked.listFiles() : null;
        if (files == null) {
            return;
        }
        for (File file : files) {
            File target = new File(dir, file.getName());
            if (!file.renameTo(target)) {
                copy(file, target);
                file.delete();
            }
        }
    }

    private static void copy(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            for (int read; (read = in.read(buffer)) != -1; ) {
                out.write(buffer, 0, read);
            }
        }
    }

    /****************************************************************************************************/
    // Threads

    /** Runs {@code work} off the main thread and hands its result back on it. */
    public static <T> void background(java.util.concurrent.Callable<T> work, Consumer<T> onDone,
            Consumer<Exception> onError) {
        IO.execute(() -> {
            try {
                T result = work.call();
                MAIN.post(() -> onDone.accept(result));
            } catch (Exception e) {
                MAIN.post(() -> onError.accept(e));
            }
        });
    }

    public static void background(Runnable work) {
        IO.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                Log.e(TAG, "Receipt work failed", e);
            }
        });
    }
}
