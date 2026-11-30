package com.micoche.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import androidx.activity.result.ActivityResult;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.util.ArrayList;

@CapacitorPlugin(
    name = "NativeSpeech",
    permissions = {
        @Permission(
            strings = { Manifest.permission.RECORD_AUDIO },
            alias = "speechRecognition"
        )
    }
)
public class NativeSpeechPlugin extends Plugin {

    private SpeechRecognizer speechRecognizer = null;
    private PluginCall activeListeningCall = null;

    @PluginMethod
    public void isAvailable(PluginCall call) {
        boolean available = SpeechRecognizer.isRecognitionAvailable(getContext());
        JSObject ret = new JSObject();
        ret.put("available", available);
        call.resolve(ret);
    }

    @PluginMethod
    public void startListening(PluginCall call) {
        if (getPermissionState("speechRecognition") != PermissionState.GRANTED) {
            requestPermissionForAlias("speechRecognition", call, "speechPermCallback");
            return;
        }
        beginRecognition(call);
    }

    @PermissionCallback
    private void speechPermCallback(PluginCall call) {
        if (getPermissionState("speechRecognition") == PermissionState.GRANTED) {
            beginRecognition(call);
        } else {
            call.reject("Permiso de micrófono denegado");
        }
    }

    private void beginRecognition(PluginCall call) {
        String lang = call.getString("language", "es-ES");
        String prompt = call.getString("prompt", "Di la nota de tu aparcamiento...");

        getActivity().runOnUiThread(() -> {
            try {
                if (SpeechRecognizer.isRecognitionAvailable(getContext())) {
                    if (speechRecognizer != null) {
                        try { speechRecognizer.destroy(); } catch (Exception ignored) {}
                    }
                    speechRecognizer = SpeechRecognizer.createSpeechRecognizer(getContext());
                    activeListeningCall = call;

                    speechRecognizer.setRecognitionListener(new RecognitionListener() {
                        @Override
                        public void onReadyForSpeech(Bundle params) {
                            notifyListeners("speechReady", new JSObject());
                        }

                        @Override
                        public void onBeginningOfSpeech() {
                            notifyListeners("speechStarted", new JSObject());
                        }

                        @Override
                        public void onRmsChanged(float rmsdB) {}

                        @Override
                        public void onBufferReceived(byte[] buffer) {}

                        @Override
                        public void onEndOfSpeech() {
                            notifyListeners("speechEnded", new JSObject());
                        }

                        @Override
                        public void onError(int error) {
                            String message = "Error " + error;
                            if (error == SpeechRecognizer.ERROR_NO_MATCH) message = "no_match";
                            else if (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) message = "timeout";
                            else if (error == SpeechRecognizer.ERROR_AUDIO) message = "audio_error";
                            else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) message = "permission_denied";

                            if (activeListeningCall != null) {
                                activeListeningCall.reject(message);
                                activeListeningCall = null;
                            }
                        }

                        @Override
                        public void onResults(Bundle results) {
                            ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                            JSObject ret = new JSObject();
                            JSArray matchesArray = new JSArray();
                            if (matches != null) {
                                for (String m : matches) {
                                    matchesArray.put(m);
                                }
                            }
                            ret.put("results", matchesArray);
                            ret.put("transcript", (matches != null && !matches.isEmpty()) ? matches.get(0) : "");
                            if (activeListeningCall != null) {
                                activeListeningCall.resolve(ret);
                                activeListeningCall = null;
                            }
                        }

                        @Override
                        public void onPartialResults(Bundle partialResults) {}

                        @Override
                        public void onEvent(int eventType, Bundle params) {}
                    });

                    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
                    intent.putExtra(RecognizerIntent.EXTRA_PROMPT, prompt);
                    intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);

                    speechRecognizer.startListening(intent);
                } else {
                    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
                    intent.putExtra(RecognizerIntent.EXTRA_PROMPT, prompt);
                    startActivityForResult(call, intent, "speechIntentResult");
                }
            } catch (Exception e) {
                call.reject("Fallo al iniciar reconocimiento: " + e.getMessage(), e);
            }
        });
    }

    @ActivityCallback
    private void speechIntentResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
            ArrayList<String> matches = result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            JSObject ret = new JSObject();
            JSArray matchesArray = new JSArray();
            if (matches != null) {
                for (String m : matches) {
                    matchesArray.put(m);
                }
            }
            ret.put("results", matchesArray);
            ret.put("transcript", (matches != null && !matches.isEmpty()) ? matches.get(0) : "");
            call.resolve(ret);
        } else {
            call.reject("Cancelado por el usuario");
        }
    }

    @PluginMethod
    public void stopListening(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            if (speechRecognizer != null) {
                try {
                    speechRecognizer.stopListening();
                } catch (Exception ignored) {}
            }
            call.resolve();
        });
    }

    @Override
    protected void handleOnDestroy() {
        if (speechRecognizer != null) {
            try {
                speechRecognizer.destroy();
            } catch (Exception ignored) {}
            speechRecognizer = null;
        }
    }
}
