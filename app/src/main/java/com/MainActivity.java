package com.samimxaf800;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

public class MainActivity extends Activity {

    private int tapCount = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        TextView title = findViewById(R.id.tvTitle);
        TextView status = findViewById(R.id.tvStatus);
        Button actionBtn = findViewById(R.id.btnAction);

        actionBtn.setOnClickListener(v -> {
            tapCount++;
            status.setText(AppUtils.formatLaunchStatus(tapCount));
            v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(100).withEndAction(() -> 
                v.animate().scaleX(1f).scaleY(1f).setDuration(100).start()).start();
        });
    }
}