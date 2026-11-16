package com.aborazan.myapp;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/** Invisible screen that only asks Android for screen-capture permission. */
public class CaptureActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        try {
            startActivityForResult(m.createScreenCaptureIntent(), 1);
        } catch (Exception e) {
            send(BubbleService.ACTION_CAPTURE_NO, 0, null);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode == RESULT_OK && data != null) {
            send(BubbleService.ACTION_CAPTURE_OK, resultCode, data);
        } else {
            send(BubbleService.ACTION_CAPTURE_NO, 0, null);
        }
    }

    private void send(String action, int code, Intent data) {
        Intent i = new Intent(this, BubbleService.class).setAction(action);
        if (data != null) i.putExtra(BubbleService.EXTRA_CODE, code).putExtra(BubbleService.EXTRA_DATA, data);
        startService(i);
        finish();
        overridePendingTransition(0, 0);
    }
}
