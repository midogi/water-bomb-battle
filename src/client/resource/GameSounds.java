package client.resource;

import client.net.SoundCue;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.UnsupportedAudioFileException;

public final class GameSounds implements AutoCloseable {
    public enum Music {
        LOBBY("lobby.wav"),
        MATCH("match.wav");

        private final String fileName;

        Music(String fileName) {
            this.fileName = fileName;
        }
    }

    // 연쇄 폭발처럼 같은 틱에 같은 이벤트가 여러 개 와도 한 번만 들리게 한다.
    private static final long SAME_SOUND_GAP_NANOS = 60_000_000L;
    private final Map<SoundCue, Clip> clips = new EnumMap<>(SoundCue.class);
    private final Map<SoundCue, Long> lastPlayed = new EnumMap<>(SoundCue.class);
    // 파일을 여는 동안 Swing 화면이나 서버 이벤트 처리가 멈추지 않게 한다.
    private final ExecutorService audio = Executors.newSingleThreadExecutor(task -> {
        Thread worker = new Thread(task, "game-audio");
        worker.setDaemon(true);
        return worker;
    });
    private Music playingMusic;
    private Music requestedMusic;
    private boolean muted;
    private Clip musicClip;

    public GameSounds() {
        audio.execute(this::loadEffects);
    }

    private void loadEffects() {
        for (SoundCue cue : SoundCue.values()) {
            Clip clip = load(cue.fileName());
            if (clip != null) clips.put(cue, clip);
        }
    }

    /** EDT에서 호출한다. 파일이 없는 소리는 조용히 건너뛴다. */
    public void play(SoundCue cue) {
        submit(() -> playEffect(cue));
    }

    /** 게임 이벤트에 해당하는 소리를 처음부터 재생한다. 음소거 중이거나 같은 소리가 직전에 재생됐으면 건너뛴다. */
    private void playEffect(SoundCue cue) {
        if (muted) return;
        Clip clip = clips.get(cue);
        if (clip == null) return;
        long now = System.nanoTime();
        Long last = lastPlayed.get(cue);
        if (last != null && now - last < SAME_SOUND_GAP_NANOS) return;
        lastPlayed.put(cue, now);
        clip.stop();
        clip.setFramePosition(0);
        clip.start();
    }

    public void playMusic(Music track) {
        submit(() -> {
            requestedMusic = track;
            changeMusic(muted ? null : track);
        });
    }

    public void stopMusic() {
        playMusic(null);
    }

    /** 음소거 중에도 현재 화면의 곡을 기억해 소리를 켜면 그 화면의 배경음을 재생한다. */
    public void setMuted(boolean value) {
        submit(() -> {
            muted = value;
            if (muted) clips.values().forEach(Clip::stop);
            changeMusic(muted ? null : requestedMusic);
        });
    }

    private void changeMusic(Music next) {
        // 로비와 대기실을 오가거나 대기실 명단이 갱신되어도 같은 곡은 그대로 이어진다.
        if (playingMusic == next) return;
        if (musicClip != null) {
            musicClip.close();
            musicClip = null;
        }
        playingMusic = next;
        if (next == null) return;

        for (SoundCue cue : List.of(SoundCue.WIN, SoundCue.LOSE, SoundCue.DRAW)) {
            Clip result = clips.get(cue);
            if (result != null) result.stop();
        }
        musicClip = load(next.fileName);
        if (musicClip != null) musicClip.loop(Clip.LOOP_CONTINUOUSLY);
    }

    private synchronized void submit(Runnable task) {
        if (!audio.isShutdown()) audio.execute(task);
    }

    @Override
    public synchronized void close() {
        if (audio.isShutdown()) return;
        audio.execute(() -> {
            changeMusic(null);
            clips.values().forEach(Clip::close);
        });
        audio.shutdown();
    }

    /** 오디오 장치나 음원 파일이 없어도 화면과 경기는 계속 동작한다. */
    private static Clip load(String name) {
        InputStream resource = GameSounds.class.getResourceAsStream("/res/sounds/" + name);
        try (InputStream raw = resource == null ? Files.newInputStream(Path.of("res", "sounds", name)) : resource;
             AudioInputStream audio = AudioSystem.getAudioInputStream(new BufferedInputStream(raw))) {
            Clip clip = AudioSystem.getClip();
            clip.open(audio);
            return clip;
        } catch (IOException | UnsupportedAudioFileException | LineUnavailableException
                 | IllegalArgumentException error) {
            System.err.println("오디오를 읽지 못했습니다: res/sounds/" + name + " (" + error.getMessage() + ")");
            return null;
        }
    }
}
