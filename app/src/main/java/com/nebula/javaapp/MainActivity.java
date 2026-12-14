package com.cinepulse.player;

import android.Manifest;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQ_CODE = 100;

    // UI Roots
    private FrameLayout rootLayout;
    private LinearLayout homeViewContainer, playerViewContainer;
    private LinearLayout videoGridContainer, folderFilterContainer;
    private EditText searchInput;

    // Player Components
    private VideoView videoView;
    private TextView titleOverlayView, timeOverlayView;
    private View gestureControlOverlay;

    // Data Structures
    private List<VideoModel> allVideos = new ArrayList<>();
    private List<VideoModel> displayedVideos = new ArrayList<>();
    private String currentFolder = "All";

    // Playback state
    private float currentPlaybackSpeed = 1.0f;
    private long touchDownTime = 0;
    private float touchDownY = 0f;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        buildCinematicUI();

        if (checkStoragePermission()) {
            loadVideosFromDevice();
        } else {
            requestStoragePermission();
        }
    }

    // ==========================================
    // PROGRAMMATIC UI ARCHITECTURE (NO XML)
    // ==========================================
    private void buildCinematicUI() {
        // Root Frame
        rootLayout = new FrameLayout(this);
        rootLayout.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootLayout.setBackgroundColor(Color.parseColor("#08080C")); // Deep Cinema Black

        // Cinematic Ambient Background Glow
        View ambientGlow = new View(this);
        FrameLayout.LayoutParams glowParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        ambientGlow.setLayoutParams(glowParams);
        GradientDrawable glowBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#120826"), Color.parseColor("#050508"), Color.parseColor("#0A1526")}
        );
        ambientGlow.setBackground(glowBg);
        rootLayout.addView(ambientGlow);

        // 1. HOME VIEW CONTAINER (Dashboard)
        homeViewContainer = new LinearLayout(this);
        homeViewContainer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        homeViewContainer.setOrientation(LinearLayout.VERTICAL);
        homeViewContainer.setPadding(32, 48, 32, 32);

        // App Branding Header
        LinearLayout headerLayout = new LinearLayout(this);
        headerLayout.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        headerLayout.setOrientation(LinearLayout.HORIZONTAL);
        headerLayout.setGravity(Gravity.CENTER_VERTICAL);

        TextView brandTitle = new TextView(this);
        brandTitle.setText("C I N E P U L S E");
        brandTitle.setTextColor(Color.parseColor("#00F0FF")); // Neon Cyan Accent
        brandTitle.setTextSize(20f);
        brandTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        headerLayout.addView(brandTitle);

        homeViewContainer.addView(headerLayout);

        // Neon Search Bar
        searchInput = new EditText(this);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 120);
        searchParams.setMargins(0, 32, 0, 24);
        searchInput.setLayoutParams(searchParams);
        searchInput.setHint("Search cinematic library...");
        searchInput.setHintTextColor(Color.parseColor("#5A5A72"));
        searchInput.setTextColor(Color.WHITE);
        searchInput.setPadding(40, 0, 40, 0);
        searchInput.setTextSize(14f);
        
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(Color.parseColor("#14141F"));
        searchBg.setCornerRadius(60f);
        searchBg.setStroke(2, Color.parseColor("#292942"));
        searchInput.setBackground(searchBg);
        
        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterVideos(s.toString());
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        homeViewContainer.addView(searchInput);

        // Folder Filter Horizontal Scroll
        HorizontalScrollView folderScroll = new HorizontalScrollView(this);
        folderScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        folderScroll.setHorizontalScrollBarEnabled(false);

        folderFilterContainer = new LinearLayout(this);
        folderFilterContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        folderFilterContainer.setOrientation(LinearLayout.HORIZONTAL);
        folderScroll.addView(folderFilterContainer);
        homeViewContainer.addView(folderScroll);

        // Video Grid/List Scroll View
        ScrollView gridScroll = new ScrollView(this);
        LinearLayout.LayoutParams gridScrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        gridScrollParams.setMargins(0, 24, 0, 0);
        gridScroll.setLayoutParams(gridScrollParams);
        gridScroll.setVerticalScrollBarEnabled(false);

        videoGridContainer = new LinearLayout(this);
        videoGridContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        videoGridContainer.setOrientation(LinearLayout.VERTICAL);
        gridScroll.addView(videoGridContainer);
        homeViewContainer.addView(gridScroll);

        rootLayout.addView(homeViewContainer);

        // 2. PLAYER VIEW CONTAINER (Cinematic Player Overlay)
        playerViewContainer = new LinearLayout(this);
        playerViewContainer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        playerViewContainer.setBackgroundColor(Color.BLACK);
        playerViewContainer.setVisibility(View.GONE);
        playerViewContainer.setOrientation(LinearLayout.VERTICAL);
        playerViewContainer.setGravity(Gravity.CENTER);

        // VideoView Frame
        FrameLayout videoFrame = new FrameLayout(this);
        videoFrame.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        
        videoView = new VideoView(this);
        videoView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        videoFrame.addView(videoView);

        // Gesture & Controls Overlays on top of video
        gestureControlOverlay = new View(this);
        gestureControlOverlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        gestureControlOverlay.setOnTouchListener(getGestureListener());
        videoFrame.addView(gestureControlOverlay);

        // Top Cinematic Bar (Title & Back)
        LinearLayout playerTopBar = new LinearLayout(this);
        playerTopBar.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 160, Gravity.TOP));
        playerTopBar.setOrientation(LinearLayout.HORIZONTAL);
        playerTopBar.setGravity(Gravity.CENTER_VERTICAL);
        playerTopBar.setPadding(48, 0, 48, 0);
        GradientDrawable topBarBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#B3000000"), Color.TRANSPARENT}
        );
        playerTopBar.setBackground(topBarBg);

        TextView backBtn = new TextView(this);
        backBtn.setText("← BACK");
        backBtn.setTextColor(Color.parseColor("#00F0FF"));
        backBtn.setTextSize(14f);
        backBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        backBtn.setPadding(24, 24, 24, 24);
        backBtn.setOnClickListener(v -> closePlayer());
        playerTopBar.addView(backBtn);

        titleOverlayView = new TextView(this);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        titleParams.setMargins(32, 0, 32, 0);
        titleOverlayView.setLayoutParams(titleParams);
        titleOverlayView.setTextColor(Color.WHITE);
        titleOverlayView.setTextSize(16f);
        titleOverlayView.setSingleLine(true);
        playerTopBar.addView(titleOverlayView);

        // Speed Control Button
        TextView speedBtn = new TextView(this);
        speedBtn.setText("1.0x SPEED");
        speedBtn.setTextColor(Color.parseColor("#FF007A")); // Neon Magenta
        speedBtn.setTextSize(12f);
        speedBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        speedBtn.setPadding(20, 12, 20, 12);
        GradientDrawable speedBg = new GradientDrawable();
        speedBg.setColor(Color.parseColor("#33120826"));
        speedBg.setCornerRadius(20f);
        speedBg.setStroke(1, Color.parseColor("#FF007A"));
        speedBtn.setBackground(speedBg);
        speedBtn.setOnClickListener(v -> togglePlaybackSpeed(speedBtn));
        playerTopBar.addView(speedBtn);

        videoFrame.addView(playerTopBar);

        // Bottom cinematic info time
        timeOverlayView = new TextView(this);
        FrameLayout.LayoutParams timeParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        timeParams.setMargins(0, 0, 48, 48);
        timeOverlayView.setLayoutParams(timeParams);
        timeOverlayView.setTextColor(Color.parseColor("#8E8EA9"));
        timeOverlayView.setTextSize(12f);
        videoFrame.addView(timeOverlayView);

        playerViewContainer.addView(videoFrame);
        rootLayout.addView(playerViewContainer);

        setContentView(rootLayout);
    }

    // ==========================================
    // MEDIA SCANNING
    // ==========================================
    private boolean checkStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
        } else {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void requestStoragePermission() {
        String perm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? 
                Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_EXTERNAL_STORAGE;
        ActivityCompat.requestPermissions(this, new String[]{perm}, PERMISSION_REQ_CODE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQ_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                loadVideosFromDevice();
            } else {
                Toast.makeText(this, "Storage permission required for video library access.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadVideosFromDevice() {
        allVideos.clear();
        List<String> folders = new ArrayList<>();
        folders.add("All");

        Uri uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        };

        try (Cursor cursor = getContentResolver().query(uri, projection, null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")) {
            if (cursor != null && cursor.moveToFirst()) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
                int nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME);
                int dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA);
                int durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION);
                int bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);

                do {
                    long id = cursor.getLong(idCol);
                    String name = cursor.getString(nameCol);
                    String data = cursor.getString(dataCol);
                    long duration = cursor.getLong(durationCol);
                    String folder = cursor.getString(bucketCol);

                    if (folder == null) folder = "Internal Storage";
                    if (!folders.contains(folder)) folders.add(folder);

                    allVideos.add(new VideoModel(id, name, data, duration, folder));
                } while (cursor.moveToNext());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        displayedVideos = new ArrayList<>(allVideos);
        populateFolderFilters(folders);
        renderVideoGrid();
    }

    // ==========================================
    // DYNAMIC RENDERING & FILTERING
    // ==========================================
    private void populateFolderFilters(List<String> folders) {
        folderFilterContainer.removeAllViews();
        for (String folder : folders) {
            TextView chip = new TextView(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, 80);
            params.setMargins(0, 0, 16, 0);
            chip.setLayoutParams(params);
            chip.setText(folder);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(32, 0, 32, 0);
            chip.setTextSize(12f);
            
            updateChipStyle(chip, folder.equals(currentFolder));

            chip.setOnClickListener(v -> {
                currentFolder = folder;
                for (int i = 0; i < folderFilterContainer.getChildCount(); i++) {
                    updateChipStyle((TextView) folderFilterContainer.getChildAt(i), false);
                }
                updateChipStyle(chip, true);
                filterVideos(searchInput.getText().toString());
            });

            folderFilterContainer.addView(chip);
        }
    }

    private void updateChipStyle(TextView chip, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(40f);
        if (active) {
            bg.setColor(Color.parseColor("#00F0FF"));
            chip.setTextColor(Color.parseColor("#08080C"));
            chip.setTypeface(null, android.graphics.Typeface.BOLD);
        } else {
            bg.setColor(Color.parseColor("#14141F"));
            bg.setStroke(1, Color.parseColor("#292942"));
            chip.setTextColor(Color.parseColor("#8E8EA9"));
            chip.setTypeface(null, android.graphics.Typeface.NORMAL);
        }
        chip.setBackground(bg);
    }

    private void filterVideos(String query) {
        displayedVideos.clear();
        for (VideoModel model : allVideos) {
            boolean matchesFolder = currentFolder.equals("All") || model.folder.equalsIgnoreCase(currentFolder);
            boolean matchesSearch = model.name.toLowerCase().contains(query.toLowerCase());
            if (matchesFolder && matchesSearch) {
                displayedVideos.add(model);
            }
        }
        renderVideoGrid();
    }

    private void renderVideoGrid() {
        videoGridContainer.removeAllViews();

        for (VideoModel video : displayedVideos) {
            LinearLayout card = new LinearLayout(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 180);
            cardParams.setMargins(0, 0, 0, 16);
            card.setLayoutParams(cardParams);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(28, 20, 28, 20);

            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(Color.parseColor("#0D0D14"));
            cardBg.setCornerRadius(24f);
            cardBg.setStroke(1, Color.parseColor("#1E1E30"));
            card.setBackground(cardBg);

            // Meta Info layout
            LinearLayout metaLayout = new LinearLayout(this);
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
            metaLayout.setLayoutParams(metaParams);
            metaLayout.setOrientation(LinearLayout.VERTICAL);

            TextView titleView = new TextView(this);
            titleView.setText(video.name);
            titleView.setTextColor(Color.WHITE);
            titleView.setTextSize(14f);
            titleView.setMaxLines(2);
            titleView.setTypeface(null, android.graphics.Typeface.BOLD);
            metaLayout.addView(titleView);

            TextView durationView = new TextView(this);
            durationView.setText(formatDuration(video.duration) + " • " + video.folder);
            durationView.setTextColor(Color.parseColor("#5A5A72"));
            durationView.setTextSize(11f);
            LinearLayout.LayoutParams durParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            durParams.setMargins(0, 8, 0, 0);
            durationView.setLayoutParams(durParams);
            metaLayout.addView(durationView);

            card.addView(metaLayout);

            // Click listener to play
            card.setOnClickListener(v -> launchPlayer(video));

            videoGridContainer.addView(card);
        }
    }

    // ==========================================
    // CINEMATIC VIDEO PLAYER & GESTURES
    // ==========================================
    private void launchPlayer(VideoModel video) {
        homeViewContainer.setVisibility(View.GONE);
        playerViewContainer.setVisibility(View.VISIBLE);

        titleOverlayView.setText(video.name);
        videoView.setVideoPath(video.path);
        videoView.setOnPreparedListener(mp -> {
            mp.start();
            timeOverlayView.setText(formatDuration(video.duration));
        });
        videoView.setOnCompletionListener(mp -> closePlayer());
    }

    private void closePlayer() {
        if (videoView.isPlaying()) {
            videoView.stopPlayback();
        }
        playerViewContainer.setVisibility(View.GONE);
        homeViewContainer.setVisibility(View.VISIBLE);
    }

    private View.OnTouchListener getGestureListener() {
        return (v, event) -> {
            switch (event.getAction()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    touchDownTime = System.currentTimeMillis();
                    touchDownY = event.getY();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                    float deltaY = event.getY() - touchDownY;
                    if (Math.abs(deltaY) > 100) {
                        if (deltaY > 0) {
                            Toast.makeText(this, "Brightness Down", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, "Brightness Up", Toast.LENGTH_SHORT).show();
                        }
                    }
                    break;
            }
            return true;
        };
    }

    private void togglePlaybackSpeed(TextView speedBtn) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (currentPlaybackSpeed == 1.0f) {
                currentPlaybackSpeed = 1.5f;
            } else if (currentPlaybackSpeed == 1.5f) {
                currentPlaybackSpeed = 2.0f;
            } else {
                currentPlaybackSpeed = 1.0f;
            }
            try {
                videoView.setPlaybackSpeed(currentPlaybackSpeed);
                speedBtn.setText(currentPlaybackSpeed + "x SPEED");
                Toast.makeText(this, "Playback Speed: " + currentPlaybackSpeed + "x", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Speed control not supported on this device version", Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, "Requires Android 6.0+", Toast.LENGTH_SHORT).show();
        }
    }

    private String formatDuration(long durationMs) {
        long seconds = (durationMs / 1000) % 60;
        long minutes = (durationMs / (1000 * 60)) % 60;
        long hours = durationMs / (1000 * 60 * 60);
        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%02d:%02d", minutes, seconds);
    }

    // Model class for local videos
    private static class VideoModel {
        long id;
        String name;
        String path;
        long duration;
        String folder;

        public VideoModel(long id, String name, String path, long duration, String folder) {
            this.id = id;
            this.name = name;
            this.path = path;
            this.duration = duration;
            this.folder = folder;
        }
    }
}
