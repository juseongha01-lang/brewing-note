package com.brewingnote.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.activity.result.ActivityResult;
import androidx.core.content.FileProvider;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import java.io.File;
import java.io.IOException;

/**
 * 원두 봉투 스캔: 카메라로 한 장 찍고, 기기 안에서 ML Kit 한국어 문자 인식을 돌려 글만 돌려줍니다.
 * 사진은 앱 캐시의 임시 파일로만 존재하며, 성공·실패·취소·예외 어느 경로든 읽은 직후 바로 지웁니다(저장·전송 없음).
 */
@CapacitorPlugin(
    name = "BagScan",
    permissions = { @Permission(alias = "camera", strings = { Manifest.permission.CAMERA }) }
)
public class BagScanPlugin extends Plugin {

    private static final String FILE_PREFIX = "bag_scan_";

    /** 촬영 중인 임시 사진 (한 번에 한 장만) */
    private File photoFile;

    @PluginMethod
    public void scanBag(PluginCall call) {
        if (getPermissionState("camera") != PermissionState.GRANTED) {
            requestPermissionForAlias("camera", call, "cameraPermissionCallback");
            return;
        }
        startCapture(call);
    }

    @PermissionCallback
    private void cameraPermissionCallback(PluginCall call) {
        if (getPermissionState("camera") == PermissionState.GRANTED) {
            startCapture(call);
        } else {
            call.reject("카메라 권한이 거부되었습니다 (permission denied)");
        }
    }

    private void startCapture(PluginCall call) {
        try {
            // 이전 실행에서 남았을 수 있는 임시 사진을 먼저 정리
            cleanupLeftovers();
            File dir = getContext().getCacheDir();
            photoFile = File.createTempFile(FILE_PREFIX, ".jpg", dir);
            Uri uri = FileProvider.getUriForFile(
                getContext(),
                getContext().getPackageName() + ".fileprovider",
                photoFile
            );
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.setClipData(ClipData.newRawUri("", uri));
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(call, intent, "captureResult");
        } catch (ActivityNotFoundException e) {
            deletePhoto();
            call.reject("카메라 앱을 찾을 수 없습니다");
        } catch (IOException | RuntimeException e) {
            deletePhoto();
            call.reject("카메라를 열지 못했습니다");
        }
    }

    @ActivityCallback
    private void captureResult(PluginCall call, ActivityResult result) {
        if (call == null) {
            deletePhoto();
            return;
        }
        if (result.getResultCode() != Activity.RESULT_OK || photoFile == null || photoFile.length() == 0) {
            deletePhoto();
            JSObject ret = new JSObject();
            ret.put("cancelled", true);
            call.resolve(ret);
            return;
        }

        final TextRecognizer recognizer;
        try {
            InputImage image = InputImage.fromFilePath(getContext(), Uri.fromFile(photoFile));
            recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            recognizer
                .process(image)
                .addOnSuccessListener(visionText -> {
                    String text = visionText.getText();
                    deletePhoto();
                    recognizer.close();
                    JSObject ret = new JSObject();
                    ret.put("text", text == null ? "" : text);
                    call.resolve(ret);
                })
                .addOnFailureListener(e -> {
                    deletePhoto();
                    recognizer.close();
                    call.reject("글자를 읽지 못했습니다");
                });
        } catch (IOException | RuntimeException e) {
            deletePhoto();
            call.reject("사진을 읽지 못했습니다");
        }
    }

    private void deletePhoto() {
        File f = photoFile;
        photoFile = null;
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private void cleanupLeftovers() {
        File[] files = getContext().getCacheDir().listFiles((d, name) -> name.startsWith(FILE_PREFIX));
        if (files == null) return;
        for (File f : files) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}
