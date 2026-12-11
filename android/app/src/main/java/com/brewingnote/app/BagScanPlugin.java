package com.brewingnote.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
 * 원두 봉투 스캔: 카메라로 한 장 찍거나(scanBag) 앨범에서 한 장 고르면(pickBag),
 * 기기 안에서 ML Kit 한국어 문자 인식을 돌려 글만 돌려줍니다.
 * 카메라 사진은 앱 캐시의 임시 파일로만 존재하며, 성공·실패·취소·예외 어느 경로든 읽은 직후 바로 지웁니다.
 * 앨범에서 고른 사진은 복사·저장하지 않고 시스템이 준 주소로 읽기만 합니다(별도 저장소 권한 없음).
 */
@CapacitorPlugin(
    name = "BagScan",
    permissions = { @Permission(alias = "camera", strings = { Manifest.permission.CAMERA }) }
)
public class BagScanPlugin extends Plugin {

    private static final String FILE_PREFIX = "bag_scan_";
    private static final String STATE_PHOTO_PATH = "bagScanPhotoPath";

    /** 촬영 중인 임시 사진 (한 번에 한 장만) */
    private File photoFile;

    /** 카메라 실행 중 MainActivity가 다시 만들어져도 임시 사진 경로를 잃지 않도록 저장 */
    @Override
    protected Bundle saveInstanceState() {
        Bundle state = super.saveInstanceState();
        File f = photoFile;
        if (f != null) {
            if (state == null) state = new Bundle();
            state.putString(STATE_PHOTO_PATH, f.getAbsolutePath());
        }
        return state;
    }

    @Override
    protected void restoreState(Bundle state) {
        super.restoreState(state);
        if (state == null) return;
        String path = state.getString(STATE_PHOTO_PATH);
        if (path == null) return;
        File f = new File(path);
        File parent = f.getParentFile();
        // 이 플러그인이 캐시에 만든 임시 파일만 복원 (그 외 경로는 무시)
        if (parent != null && parent.equals(getContext().getCacheDir()) && f.getName().startsWith(FILE_PREFIX)) {
            photoFile = f;
        }
    }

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

        recognizeImage(call, Uri.fromFile(photoFile), true);
    }

    /** 앨범(시스템 포토 피커)에서 사진 한 장 고르기: 별도 저장소 권한이 필요 없습니다 */
    @PluginMethod
    public void pickBag(PluginCall call) {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
                intent.setType("image/*");
            } else {
                intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("image/*");
            }
            startActivityForResult(call, intent, "pickResult");
        } catch (ActivityNotFoundException e) {
            call.reject("사진을 고를 앱을 찾을 수 없습니다");
        } catch (RuntimeException e) {
            call.reject("앨범을 열지 못했습니다");
        }
    }

    @ActivityCallback
    private void pickResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        Intent data = result.getData();
        Uri uri = data == null ? null : data.getData();
        if (uri == null && data != null && data.getClipData() != null && data.getClipData().getItemCount() > 0) {
            uri = data.getClipData().getItemAt(0).getUri();
        }
        if (result.getResultCode() != Activity.RESULT_OK || uri == null) {
            JSObject ret = new JSObject();
            ret.put("cancelled", true);
            call.resolve(ret);
            return;
        }
        recognizeImage(call, uri, false);
    }

    /** 카메라·앨범 공통: 한국어 문자 인식을 돌려 { text }로 응답합니다. deleteTemp가 true면 끝난 뒤 임시 사진을 지웁니다 */
    private void recognizeImage(PluginCall call, Uri uri, boolean deleteTemp) {
        final TextRecognizer recognizer;
        try {
            InputImage image = InputImage.fromFilePath(getContext(), uri);
            recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            recognizer
                .process(image)
                .addOnSuccessListener(visionText -> {
                    String text = visionText.getText();
                    if (deleteTemp) deletePhoto();
                    recognizer.close();
                    JSObject ret = new JSObject();
                    ret.put("text", text == null ? "" : text);
                    call.resolve(ret);
                })
                .addOnFailureListener(e -> {
                    if (deleteTemp) deletePhoto();
                    recognizer.close();
                    call.reject("글자를 읽지 못했습니다");
                });
        } catch (IOException | RuntimeException e) {
            if (deleteTemp) deletePhoto();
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
