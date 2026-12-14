/* ... (previous code) ... */
    private void togglePlaybackSpeed(TextView speedBtn) {
        // VideoView does not support setPlaybackSpeed directly. 
        // Implementation requires MediaPlayer/ExoPlayer integration.
        Toast.makeText(this, "Speed control requires custom player implementation", Toast.LENGTH_SHORT).show();
    }
/* ... (rest of code) ... */