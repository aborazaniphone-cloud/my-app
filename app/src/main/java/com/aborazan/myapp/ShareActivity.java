package com.aborazan.myapp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Receives text from "Share" or the text-selection menu and saves it to the clipboard history. */
public class ShareActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent i = getIntent();
        CharSequence t = null;
        if (Intent.ACTION_PROCESS_TEXT.equals(i.getAction())) {
            t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        } else if (Intent.ACTION_SEND.equals(i.getAction())) {
            t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        }
        if (t != null && t.toString().trim().length() > 0) {
            Store.addClip(this, t.toString());
            Toast.makeText(this, "📋 انحفظ في حافظة لقطة", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "ما فيه نص أحفظه", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
