package com.web2native.fast;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Launcher screen where the user pastes the website URL to wrap. */
public class UrlEntryActivity extends Activity {

    public static final String EXTRA_URL = "com.web2native.fast.EXTRA_URL";
    public static final String PREFS = "web2native_state";
    public static final String KEY_LAST_URL = "last_url";

    private EditText field;

    /** Validate pasted text without depending on any particular website. */
    static String normalizeUrl(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        Uri uri = Uri.parse(value);
        if (uri.getScheme() == null) {
            value = "https://" + value;
        } else if (!"http".equalsIgnoreCase(uri.getScheme())
                && !"https".equalsIgnoreCase(uri.getScheme())) {
            return null;
        }
        uri = Uri.parse(value);
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme)
                && !"https".equalsIgnoreCase(scheme))) {
            return null;
        }
        if (uri.getHost() == null || uri.getHost().isEmpty()) {
            return null;
        }
        return value;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackgroundColor(Color.rgb(19, 23, 34));
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Web2Native");
        title.setTextColor(Color.WHITE);
        title.setTextSize(24f);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Paste any http(s) website URL");
        hint.setTextColor(Color.rgb(160, 174, 192));
        hint.setTextSize(14f);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint);

        field = new EditText(this);
        field.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        field.setSingleLine(true);
        field.setTextColor(Color.WHITE);
        field.setHint("https://example.com");
        field.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST_URL, ""));
        root.addView(field);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);

        Button paste = new Button(this);
        paste.setText("Paste");
        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                pasteUrl();
            }
        });
        buttons.addView(paste);

        Button open = new Button(this);
        open.setText("Open");
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openUrl();
            }
        });
        buttons.addView(open);
        root.addView(buttons);

        setContentView(root);
    }

    private void pasteUrl() {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) {
            Toast.makeText(this, "Nothing on the clipboard", Toast.LENGTH_LONG).show();
            return;
        }
        field.setText(clip.getItemAt(0).getText().toString());
    }

    private void openUrl() {
        String url = normalizeUrl(field.getText().toString());
        if (url == null) {
            Toast.makeText(this, "Enter a valid http(s) URL", Toast.LENGTH_LONG).show();
            return;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_LAST_URL, url).commit();

        if (OverlayState.active) {
            Intent close = new Intent(this, OverlayService.class);
            close.setAction("com.web2native.fast.CLOSE_OVERLAY");
            close.putExtra(EXTRA_URL, url);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(close);
            } else {
                startService(close);
            }
        } else {
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra(EXTRA_URL, url);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        }
        finish();
    }
}
