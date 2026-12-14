    package com.nebula.hello;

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
            buildDynamicUi();
        }

        private void buildDynamicUi() {
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setGravity(Gravity.CENTER);
    root.setPadding(48, 48, 48, 48);
    root.setBackgroundColor(Color.parseColor("#0A0F1D"));

    TextView title = new TextView(this);
    title.setText("HelloNebula");
    title.setTextSize(26f);
    title.setTextColor(Color.parseColor("#00FF9D"));
    title.setGravity(Gravity.CENTER);

    TextView subtitle = new TextView(this);
    subtitle.setText("Built in Java with Nebula IDE");
    subtitle.setTextSize(14f);
    subtitle.setTextColor(Color.parseColor("#B0C4DE"));
    subtitle.setPadding(0, 16, 0, 32);

    Button button = new Button(this);
    button.setText("Tap Counter: 0");
    button.setOnClickListener(v -> {
        tapCount++;
        button.setText("Tap Counter: " + tapCount);
    });

    root.addView(title);
    root.addView(subtitle);
    root.addView(button);
    setContentView(root);
}
    }