package diy.hpcast;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.widget.*;

public class MainActivity extends Activity {
    private EditText ip;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences p = getSharedPreferences("c", 0);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(48, 160, 48, 48);
        ip = new EditText(this);
        ip.setHint("IP ESP32, contoh 192.168.43.20");
        ip.setText(p.getString("ip", ""));
        Button start = new Button(this), stop = new Button(this);
        start.setText("Mulai");
        stop.setText("Berhenti");
        start.setOnClickListener(v -> {
            p.edit().putString("ip", ip.getText().toString().trim()).apply();
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            startActivityForResult(m.createScreenCaptureIntent(), 1);
        });
        stop.setOnClickListener(v -> stopService(new Intent(this, CastService.class)));
        l.addView(ip); l.addView(start); l.addView(stop);
        setContentView(l);
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        if (req != 1 || result != RESULT_OK) return;
        startForegroundService(new Intent(this, CastService.class)
                .putExtra("ip", ip.getText().toString().trim())
                .putExtra("code", result).putExtra("data", data));
    }
}
