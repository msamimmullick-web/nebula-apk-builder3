    package com.nebula.javaapp;

    import android.app.Activity;
    import android.graphics.Color;
    import android.os.Bundle;
    import android.view.Gravity;
    import android.widget.Button;
    import android.widget.LinearLayout;
    import android.widget.TextView;

    public class MainActivity extends Activity {

        private int tapCount = 0;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setContentView(R.layout.activity_main);
        }

        @Override
protected void onStart() {
    super.onStart();
    TextView title = findViewById(R.id.tvTitle);
    TextView status = findViewById(R.id.tvStatus);
    Button actionBtn = findViewById(R.id.btnAction);
    if (title != null) {
        title.setText("NebulaJavaApp");
    }
    if (actionBtn != null && status != null) {
        actionBtn.setOnClickListener(v -> {
            tapCount++;
            status.setText(AppUtils.formatLaunchStatus(tapCount));
        });
    }
}
    }