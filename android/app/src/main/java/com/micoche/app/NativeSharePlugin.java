package com.micoche.app;

import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;

@CapacitorPlugin(name = "NativeShare")
public class NativeSharePlugin extends Plugin {

    @PluginMethod
    public void share(PluginCall call) {
        String title = call.getString("title", "Compartir ubicación");
        String text = call.getString("text", "");
        String url = call.getString("url", "");
        String dialogTitle = call.getString("dialogTitle", "Compartir vía");

        String fullContent = text;
        if (url != null && !url.isEmpty() && (text == null || !text.contains(url))) {
            fullContent = (fullContent != null && !fullContent.isEmpty()) ? fullContent + "\n" + url : url;
        }

        try {
            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.setType("text/plain");
            sendIntent.putExtra(Intent.EXTRA_SUBJECT, title);
            sendIntent.putExtra(Intent.EXTRA_TEXT, fullContent);

            Intent chooser = Intent.createChooser(sendIntent, dialogTitle);
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(chooser);

            JSObject ret = new JSObject();
            ret.put("completed", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Error al compartir: " + e.getMessage(), e);
        }
    }

    @PluginMethod
    public void shareFile(PluginCall call) {
        String fileName = call.getString("fileName", "MiCoche-latest.apk");
        String mimeType = call.getString("mimeType", "application/vnd.android.package-archive");
        String title = call.getString("title", "Compartir MiCoche");
        String text = call.getString("text", "Te envío la app MiCoche (APK)");
        String dialogTitle = call.getString("dialogTitle", "Compartir MiCoche vía");

        try {
            File targetFile = new File(getContext().getCacheDir(), fileName);
            if (!targetFile.exists() || targetFile.length() == 0) {
                call.reject("El archivo APK no existe en caché: " + fileName);
                return;
            }

            Uri contentUri = FileProvider.getUriForFile(
                getContext(),
                getContext().getPackageName() + ".fileprovider",
                targetFile
            );

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType(mimeType);
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, title);
            shareIntent.putExtra(Intent.EXTRA_TEXT, text);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(shareIntent, dialogTitle);
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getContext().startActivity(chooser);

            JSObject ret = new JSObject();
            ret.put("completed", true);
            ret.put("size", targetFile.length());
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Error al compartir archivo APK: " + e.getMessage(), e);
        }
    }

    @PluginMethod
    public void shareLogEmail(PluginCall call) {
        String fileName = call.getString("fileName", "micoche-log.txt");
        String content = call.getString("content", "");
        String emailTo = call.getString("email", "srindetic@gmail.com");
        String subject = call.getString("subject", "MiCoche");
        String body = call.getString("body", "Adjunto registro de diagnóstico de MiCoche.");

        try {
            File targetFile = new File(getContext().getCacheDir(), fileName);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(targetFile, false)) {
                fos.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }

            Uri contentUri = FileProvider.getUriForFile(
                getContext(),
                getContext().getPackageName() + ".fileprovider",
                targetFile
            );

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/plain");
            shareIntent.putExtra(Intent.EXTRA_EMAIL, new String[]{emailTo});
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, subject);
            shareIntent.putExtra(Intent.EXTRA_TEXT, body);
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            shareIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            try {
                shareIntent.setPackage("com.google.android.gm");
                getContext().startActivity(shareIntent);
            } catch (android.content.ActivityNotFoundException ex) {
                shareIntent.setPackage(null);
                Intent chooser = Intent.createChooser(shareIntent, "Enviar Log a " + emailTo);
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                getContext().startActivity(chooser);
            }

            JSObject ret = new JSObject();
            ret.put("completed", true);
            ret.put("size", targetFile.length());
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Error al enviar log: " + e.getMessage(), e);
        }
    }
}
