package client.resource;

import client.net.SoundCue;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.UnsupportedAudioFileException;

public final class GameSounds {
    // 연쇄 폭발처럼 같은 틱에 같은 이벤트가 여러 개 와도 한 번만 들리게 한다.
    private static final long SAME_SOUND_GAP_NANOS = 60_000_000L;
    private final Map<SoundCue, Clip> clips = new EnumMap<>(SoundCue.class);
    private final Map<SoundCue, Long> lastPlayed = new EnumMap<>(SoundCue.class);

    public GameSounds() {
        for (SoundCue cue : SoundCue.values()) {
            Clip clip = load(cue.fileName());
            if (clip != null) clips.put(cue, clip);
        }
    }

    /** EDT에서 호출한다. 파일이 없는 소리는 조용히 건너뛴다. */
    public void play(SoundCue cue) {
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

    /** 이미지와 달리 효과음이 없어도 게임은 돌아가야 하므로 예외 대신 null을 반환한다. */
    private static Clip load(String name) {
        InputStream resource = GameSounds.class.getResourceAsStream("/res/sounds/" + name);
        try (InputStream raw = resource == null ? Files.newInputStream(Path.of("res", "sounds", name)) : resource;
             AudioInputStream audio = AudioSystem.getAudioInputStream(new BufferedInputStream(raw))) {
            Clip clip = AudioSystem.getClip();
            clip.open(audio);
            return clip;
        } catch (IOException | UnsupportedAudioFileException | LineUnavailableException
                 | IllegalArgumentException error) {
            System.err.println("효과음을 읽지 못했습니다: res/sounds/" + name + " (" + error.getMessage() + ")");
            return null;
        }
    }
}