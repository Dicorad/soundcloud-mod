package com.dicorad.export;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.appcompat.widget.AppCompatTextView;
import androidx.media3.common.Player;

import com.dicorad.settings.ModPrefs;

public class DicoradExportButton extends AppCompatTextView implements View.OnClickListener {

    public DicoradExportButton(Context context) {
        super(context);
        init();
    }

    public DicoradExportButton(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DicoradExportButton(Context context, android.util.AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        setClickable(true);
        setOnClickListener(this);
    }

    private static boolean isPlaybackActive(Context context) {
        int state = 0;
        Object active = null;
        try {
            active = ModPrefs.getActivePlayer();
        } catch (Throwable error) {
            TelegramExporter.reportError(context, error);
        }
        if (active != null) {
            try {
                Player player = (Player) active;
                int playerState = player.e();
                boolean playWhenReady = player.k();
                if (playerState == 3) {
                    state = playWhenReady ? 3 : 2;
                } else if (playerState == 2) {
                    state = playWhenReady ? 4 : 2;
                } else if (playerState == 1 || playerState == 4) {
                    state = 1;
                } else {
                    state = 0;
                }
            } catch (Throwable mediaError) {
                TelegramExporter.reportError(context, mediaError);
                state = 0;
            }
            if (state == 0) {
                try {
                    java.lang.reflect.Method getState = active.getClass().getMethod("getPlaybackState");
                    Object value = getState.invoke(active);
                    if (value instanceof Integer) {
                        state = ((Integer) value).intValue();
                    } else if (value != null) {
                        java.lang.reflect.Method stateMethod = value.getClass().getMethod("getState");
                        Object nested = stateMethod.invoke(value);
                        if (nested instanceof Integer) {
                            state = ((Integer) nested).intValue();
                        }
                    }
                } catch (Throwable reflectionError) {
                    TelegramExporter.reportError(context, reflectionError);
                    state = 0;
                }
            }
        }
        Log.i("DicoradMod", "playbackState=" + state);
        return state == 2 || state == 1;
    }

    @Override
    public void onClick(View view) {
        Context context = getContext();
        if (context == null) {
            return;
        }
        TrackTracker.resolveActiveTrack(context);
        if (isPlaybackActive(context)) {
            Log.i("DicoradMod", "click blocked: STATE_PAUSED/STOPPED");
            return;
        }

        Context resolved = context;
        while (!(resolved instanceof Activity) && resolved instanceof ContextWrapper) {
            Context base = ((ContextWrapper) resolved).getBaseContext();
            if (base == null || base == resolved) {
                break;
            }
            resolved = base;
        }

        try {
            AlertDialog.Builder builder = new AlertDialog.Builder(resolved);
            builder.setTitle("EXPORT TRACK");
            builder.setPositiveButton("TELEGRAM", new TelegramClick(context));
            builder.setNeutralButton("DOWNLOADS", new DownloadsClick(context));
            AlertDialog dialog = builder.show();
            Window window = dialog.getWindow();
            if (window != null) {
                window.getDecorView().setFitsSystemWindows(true);
                WindowManager.LayoutParams params = window.getAttributes();
                int topOffset = Math.round(48f * context.getResources().getDisplayMetrics().density);
                params.y = topOffset;
                window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                window.setAttributes(params);
            }
        } catch (Throwable error) {
            TelegramExporter.reportError(context, error);
            Log.e("DICORAD_SAVE", "dialog err", error);
        }
    }

    static final class TelegramClick implements DialogInterface.OnClickListener {
        private final Context context;

        TelegramClick(Context context) {
            this.context = context;
        }

        @Override
        public void onClick(DialogInterface dialog, int which) {
            TelegramExporter.export(context);
        }
    }

    static final class DownloadsClick implements DialogInterface.OnClickListener {
        private final Context context;

        DownloadsClick(Context context) {
            this.context = context;
        }

        @Override
        public void onClick(DialogInterface dialog, int which) {
            TelegramExporter.saveToDownloads(context);
        }
    }
}
