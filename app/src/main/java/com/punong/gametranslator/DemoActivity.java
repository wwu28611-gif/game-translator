package com.punong.gametranslator;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 假的英文遊戲畫面，用來確認翻譯正常。 */
public class DemoActivity extends Activity {
    private static final String[] TALK = {
            "The old bridge is broken. You need to find three pieces of wood before the sun goes down.",
            "Be careful! There are wolves in the forest at night. Take this torch with you.",
            "Well done, traveler. Here is your reward. Come back tomorrow for a new quest."};
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView talk;
    private int page, taps;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding((int) (28 * d), (int) (90 * d), (int) (28 * d), 0);
        box.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF2B4A6B, 0xFF16321F}));
        add(box, "Forest Village", 30);
        add(box, "HP 120 / 150", 18);
        for (String s : new String[]{"Continue", "Inventory", "Settings"}) {
            Button t = new Button(this);
            t.setText(s); t.setTextSize(20); t.setAllCaps(false);
            t.setOnClickListener(v -> talk.setText("You pressed the button " + (++taps) + " times. The door is open now."));
            box.addView(t, new LinearLayout.LayoutParams((int) (220 * d), (int) (64 * d)));
        }
        talk = add(box, TALK[0], 21);
        talk.setPadding(0, (int) (60 * d), 0, 0);
        setContentView(box);
        h.postDelayed(this::turn, 15000);
    }

    private void turn() { talk.setText(TALK[++page % TALK.length]); h.postDelayed(this::turn, 15000); }

    private TextView add(LinearLayout box, String s, int size) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(0xFFFFFFFF);
        box.addView(t);
        return t;
    }

    @Override protected void onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy(); }
}
