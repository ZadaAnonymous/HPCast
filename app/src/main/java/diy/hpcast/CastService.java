package diy.hpcast;

import android.app.*;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.widget.Toast;
import java.io.*;
import java.net.*;

/** Menangkap layar 240x320 dan mengirim JPEG ke ESP32 (WebSocket port 81). */
public class CastService extends Service {
    private static final int W = 240, H = 320;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Thread sender;
    private volatile boolean running;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (running || i == null) return START_NOT_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("c", "HP Cast", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "c").setContentTitle("HP Cast aktif")
                .setSmallIcon(android.R.drawable.ic_menu_slideshow).build());
        projection = getSystemService(MediaProjectionManager.class)
                .getMediaProjection(i.getIntExtra("code", 0), i.getParcelableExtra("data"));
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopSelf(); }
        }, new Handler(Looper.getMainLooper()));
        reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3);
        display = projection.createVirtualDisplay("c", W, H, 160,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
        running = true;
        String ip = i.getStringExtra("ip");
        sender = new Thread(() -> send(ip));
        sender.start();
        return START_NOT_STICKY;
    }

    private byte[] grab() {
        Image img = reader.acquireLatestImage();
        if (img == null) return null;
        Image.Plane p = img.getPlanes()[0];
        Bitmap full = Bitmap.createBitmap(p.getRowStride() / p.getPixelStride(), H, Bitmap.Config.ARGB_8888);
        full.copyPixelsFromBuffer(p.getBuffer());
        img.close();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0); o.write(0); o.write(0); o.write(0);          // posisi x,y
        Bitmap.createBitmap(full, 0, 0, W, H).compress(Bitmap.CompressFormat.JPEG, 55, o);
        return o.toByteArray();
    }

    private void send(String ip) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, 81), 5000);
            s.setSoTimeout(8000);
            s.setTcpNoDelay(true);
            OutputStream out = s.getOutputStream();
            DataInputStream in = new DataInputStream(s.getInputStream());
            out.write(("GET / HTTP/1.1\r\nHost: " + ip + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes());
            int tail = 0;
            while (tail != 0x0D0A0D0A) tail = (tail << 8) | in.readUnsignedByte();
            byte[] last = null, ack = new byte[3];
            long sentAt = 0;
            while (running) {
                byte[] f = grab();
                if (f != null) last = f;
                else if (last == null || System.currentTimeMillis() - sentAt < 2000) { Thread.sleep(20); continue; }
                if (last.length > 60000) continue;
                ByteArrayOutputStream m = new ByteArrayOutputStream();
                m.write(0x82);
                if (last.length < 126) m.write(0x80 | last.length);
                else { m.write(0xFE); m.write(last.length >> 8); m.write(last.length); }
                m.write(new byte[4]);                             // mask nol
                m.write(last);
                out.write(m.toByteArray());
                in.readFully(ack);                                // tunggu ESP32 selesai
                sentAt = System.currentTimeMillis();
                Thread.sleep(80);                                 // maks. sekitar 10 fps agar tidak panas
            }
        } catch (Exception e) {
            if (running) new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(this, "Cast putus: " + e.getMessage(), Toast.LENGTH_LONG).show());
        }
        stopSelf();
    }

    @Override public void onDestroy() {
        running = false;
        if (sender != null) sender.interrupt();
        if (display != null) display.release();
        if (projection != null) projection.stop();
        super.onDestroy();
    }
}
