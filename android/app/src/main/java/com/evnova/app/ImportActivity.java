package com.evnova.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.util.zip.*;

public final class ImportActivity extends Activity {
    private static final int PICK_ZIP = 4107;
    private TextView status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        showScreen();
        if (hasGameFiles()) launchGame();
    }

    private File gameFolder() { return new File(getExternalFilesDir(null), "EV Nova"); }
    private boolean hasGameFiles() { return new File(gameFolder(), "EV Nova.exe").isFile(); }

    private void showScreen() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(36, 48, 36, 36);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView heading = new TextView(this);
        heading.setText("EV Nova – Game files");
        heading.setTextSize(24);
        layout.addView(heading);
        TextView instructions = new TextView(this);
        instructions.setText("Select your original EV_Nova_Community_Edition.zip file. The game files will be copied into EV Nova's app folder. The ZIP is not included in the app.");
        instructions.setTextSize(16);
        instructions.setPadding(0, 24, 0, 24);
        layout.addView(instructions);
        Button choose = new Button(this);
        choose.setText("Choose game ZIP");
        choose.setOnClickListener(v -> chooseZip());
        layout.addView(choose);
        status = new TextView(this);
        status.setText("Game files have not been imported yet.");
        status.setTextSize(14);
        status.setPadding(0, 24, 0, 0);
        layout.addView(status);
        setContentView(layout);
    }

    private void chooseZip() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        startActivityForResult(intent, PICK_ZIP);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_ZIP || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        status.setText("Importing game files… Please keep EV Nova open.");
        Uri uri = data.getData();
        new Thread(() -> {
            try {
                extractZip(uri);
                runOnUiThread(() -> {
                    if (hasGameFiles()) launchGame();
                    else status.setText("EV Nova.exe was not found. Select the original ZIP containing the EV Nova folder.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Import failed: " + e.getMessage()));
            }
        }, "EVNova-Game-Import").start();
    }

    private void extractZip(Uri uri) throws Exception {
        File base = getExternalFilesDir(null);
        if (base == null) throw new Exception("Android storage is unavailable.");
        File root = base.getCanonicalFile();
        byte[] buffer = new byte[65536];
        int entries = 0;
        InputStream raw = getContentResolver().openInputStream(uri);
        if (raw == null) throw new Exception("Cannot open selected ZIP.");
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if (name.startsWith("/") || name.equals("..") || name.contains("../")) throw new Exception("Unsafe path in ZIP.");
                File out = new File(root, name).getCanonicalFile();
                if (!out.toPath().startsWith(root.toPath())) throw new Exception("Unsafe path in ZIP.");
                if (entry.isDirectory()) {
                    if (!out.exists() && !out.mkdirs()) throw new Exception("Cannot create game folder.");
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) throw new Exception("Cannot create game folder.");
                    try (BufferedOutputStream file = new BufferedOutputStream(new FileOutputStream(out))) {
                        int n;
                        while ((n = zip.read(buffer)) != -1) file.write(buffer, 0, n);
                    }
                }
                entries++;
                zip.closeEntry();
            }
        }
        if (entries == 0) throw new Exception("The ZIP appears to be empty.");
    }

    private void launchGame() {
        startActivity(new Intent(this, EVNovaActivity.class));
        finish();
    }
}