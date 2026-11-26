package android.print;

import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;

import java.io.File;

/**
 * Writes a WebView's print output straight to a PDF file, without the system print dialog.
 * (Lives in android.print because the result callbacks can only be made from this package.)
 */
public final class PdfPrint {
    public interface Done { void ok(File f); void fail(String why); void stage(String s); }

    public static void write(final PrintDocumentAdapter a, PrintAttributes attrs, final File out, final Done d) {
        d.stage("التحويل بدأ");
        a.onStart();
        a.onLayout(null, attrs, null, new PrintDocumentAdapter.LayoutResultCallback() {
            @Override public void onLayoutFinished(PrintDocumentInfo info, boolean changed) {
                d.stage("الصفحات ترتبت" + (info != null && info.getPageCount() > 0 ? " (" + info.getPageCount() + ")" : ""));
                final ParcelFileDescriptor fd;
                try {
                    fd = ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE | ParcelFileDescriptor.MODE_READ_WRITE);
                } catch (Exception e) { d.fail("ملف: " + e.getMessage()); return; }
                a.onWrite(new PageRange[]{PageRange.ALL_PAGES}, fd, new CancellationSignal(), new PrintDocumentAdapter.WriteResultCallback() {
                    @Override public void onWriteFinished(PageRange[] pages) {
                        try { fd.close(); } catch (Exception ignored) {}
                        a.onFinish();
                        d.ok(out);
                    }
                    @Override public void onWriteFailed(CharSequence error) {
                        try { fd.close(); } catch (Exception ignored) {}
                        a.onFinish();
                        d.fail("كتابة: " + error);
                    }
                    @Override public void onWriteCancelled() { d.fail("انلغى"); }
                });
            }
            @Override public void onLayoutFailed(CharSequence error) { d.fail("ترتيب الصفحات: " + error); }
            @Override public void onLayoutCancelled() { d.fail("انلغى"); }
        }, null);
    }
}
