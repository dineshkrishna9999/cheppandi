package com.dinesh.cheppandi;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/** One conversation with Gemini Live. All callbacks come on the main thread. */
final class LiveTalk {

    interface Listener {
        void onVoice(byte[] pcm);

        void onHeard(String text);

        void onSaid(String text);

        void onTool(String name, JSONObject arguments);

        void onTurnDone();

        /**
         * The conversation could not start, or it broke. Not called after {@link #close}.
         * Refused means that Google answered but did not start it, for example when the free limit is used up.
         */
        void onLost(boolean refused);
    }

    private static final String TAG = "CheppandiLive";
    private static final String URL = "https://generativelanguage.googleapis.com/ws/"
            + "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
    private static final int CLOSE_NORMAL = 1000;
    private static final int SETUP_TIMEOUT_MS = 8_000;
    private static final String MIC_TYPE = "audio/pcm;rate=" + Mic.RATE;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .pingInterval(10, TimeUnit.SECONDS)
            .build();
    private final WebSocket socket;
    /** What was said before the connection was ready. Guarded by this. */
    private final Queue<String> waiting = new ArrayDeque<>();
    private boolean ready;
    private volatile boolean closed;

    LiveTalk(String key, JSONObject setup, Listener listener) {
        this.listener = listener;
        Request request = new Request.Builder().url(URL).header("x-goog-api-key", key).build();
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
                webSocket.send(setup.toString());
            }

            @Override
            public void onMessage(@NonNull WebSocket webSocket, @NonNull ByteString bytes) {
                read(bytes.utf8());
            }

            @Override
            public void onMessage(@NonNull WebSocket webSocket, @NonNull String text) {
                read(text);
            }

            @Override
            public void onClosing(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
                lost("closed by the server: " + code + " " + reason, null, !isReady());
            }

            @Override
            public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable t, @Nullable Response response) {
                lost("failed", t, false);
            }
        });
        main.postDelayed(() -> {
            if (!isReady()) lost("no answer to the setup", null, false);
        }, SETUP_TIMEOUT_MS);
    }

    static JSONObject setup(String model, String voice, String language, String prompt, JSONArray tools)
            throws JSONException {
        JSONObject speech = new JSONObject()
                .put("languageCode", language)
                .put("voiceConfig", new JSONObject()
                        .put("prebuiltVoiceConfig", new JSONObject().put("voiceName", voice)));
        JSONObject generation = new JSONObject()
                .put("responseModalities", new JSONArray().put("AUDIO"))
                .put("speechConfig", speech)
                .put("thinkingConfig", new JSONObject().put("thinkingLevel", "MINIMAL"));
        return new JSONObject().put("setup", new JSONObject()
                .put("model", "models/" + model)
                .put("generationConfig", generation)
                .put("systemInstruction", new JSONObject()
                        .put("parts", new JSONArray().put(new JSONObject().put("text", prompt))))
                .put("tools", new JSONArray().put(new JSONObject().put("functionDeclarations", tools)))
                .put("inputAudioTranscription", new JSONObject())
                .put("outputAudioTranscription", new JSONObject())
                .put("realtimeInputConfig", new JSONObject()
                        .put("automaticActivityDetection", new JSONObject().put("silenceDurationMs", 500))));
    }

    void sendSound(byte[] pcm) {
        send("audio", new JSONObject(Map.of(
                "data", Base64.encodeToString(pcm, Base64.NO_WRAP), "mimeType", MIC_TYPE)));
    }

    /** A message from the TV itself, not from the person. */
    void sendNote(String text) {
        send("text", text);
    }

    synchronized boolean isReady() {
        return ready;
    }

    void close() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        socket.close(CLOSE_NORMAL, null);
        client.dispatcher().executorService().shutdown();
    }

    private synchronized void send(String kind, Object value) {
        String message = new JSONObject(Map.of("realtimeInput", new JSONObject(Map.of(kind, value)))).toString();
        if (ready) socket.send(message);
        else waiting.add(message);
    }

    private void read(String text) {
        try {
            JSONObject message = new JSONObject(text);
            if (message.has("setupComplete")) {
                sendWaiting();
                return;
            }
            JSONObject content = message.optJSONObject("serverContent");
            if (content != null) readContent(content);
            JSONObject toolCall = message.optJSONObject("toolCall");
            if (toolCall != null) readTools(toolCall.getJSONArray("functionCalls"));
        } catch (JSONException e) {
            Log.w(TAG, "Unreadable message", e);
        }
    }

    private synchronized void sendWaiting() {
        ready = true;
        for (String message : waiting) socket.send(message);
        waiting.clear();
    }

    private void readContent(JSONObject content) throws JSONException {
        String heard = transcript(content, "inputTranscription");
        if (!heard.isEmpty()) tell(() -> listener.onHeard(heard));
        String said = transcript(content, "outputTranscription");
        if (!said.isEmpty()) tell(() -> listener.onSaid(said));
        JSONObject modelTurn = content.optJSONObject("modelTurn");
        JSONArray parts = modelTurn == null ? null : modelTurn.optJSONArray("parts");
        for (int i = 0; parts != null && i < parts.length(); i++) {
            JSONObject sound = parts.getJSONObject(i).optJSONObject("inlineData");
            if (sound == null) continue;
            byte[] pcm = Base64.decode(sound.getString("data"), Base64.DEFAULT);
            tell(() -> listener.onVoice(pcm));
        }
        if (content.optBoolean("turnComplete")) tell(listener::onTurnDone);
    }

    private void readTools(JSONArray calls) throws JSONException {
        // Every tool ends the talk, so the first call is the only one that counts and it needs no answer.
        JSONObject call = calls.getJSONObject(0);
        JSONObject arguments = call.optJSONObject("args");
        String name = call.getString("name");
        tell(() -> listener.onTool(name, arguments == null ? new JSONObject() : arguments));
    }

    private static String transcript(JSONObject content, String kind) {
        JSONObject transcription = content.optJSONObject(kind);
        return transcription == null ? "" : transcription.optString("text");
    }

    private void lost(String reason, @Nullable Throwable error, boolean refused) {
        if (closed) return;
        Log.w(TAG, "Conversation " + reason, error);
        tell(() -> {
            close();
            listener.onLost(refused);
        });
    }

    private void tell(Runnable callback) {
        main.post(() -> {
            if (!closed) callback.run();
        });
    }
}
