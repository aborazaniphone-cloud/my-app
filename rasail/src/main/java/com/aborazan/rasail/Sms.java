package com.aborazan.rasail;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One received SMS, already sorted into a category. */
final class Sms {
    static final int BANK = 0, OTP = 1, ADS = 2, PERSONAL = 3, OTHER = 4, CATS = 5;

    final long id, date;
    final String address, body, code, bank, search;
    final int cat;

    Sms(long id, String address, String body, long date) {
        this.id = id;
        this.address = address == null ? "" : address;
        this.body = body == null ? "" : body;
        this.date = date;
        this.cat = Classify.category(this.address, this.body);
        this.code = cat == OTP ? Classify.code(this.body) : null;
        this.bank = Classify.bankName(this.address);
        this.search = (Classify.norm(this.address) + "\n" + Classify.norm(this.body)).toLowerCase(Locale.ROOT);
    }

    /** Who sent it, as people know them. */
    String who() { return bank != null ? bank + " · " + address : address; }

    /** Every message in the inbox, newest first. */
    static List<Sms> readInbox(ContentResolver cr) {
        List<Sms> out = new ArrayList<>();
        try (Cursor c = cr.query(Uri.parse("content://sms/inbox"),
                new String[]{"_id", "address", "body", "date"}, null, null, "date DESC")) {
            if (c == null) return out;
            while (c.moveToNext()) {
                out.add(new Sms(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)));
            }
        } catch (RuntimeException e) {
            // no permission or no SMS provider on this device: an empty inbox
        }
        return out;
    }
}
