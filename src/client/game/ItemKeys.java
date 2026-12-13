package client.game;

import java.awt.Component;
import java.awt.GridLayout;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.io.IOException;
import java.nio.file.*;
import javax.swing.*;

/** 슬롯 순서는 그대로 두고 사용 키만 바꾼다. 숫자는 보조 키패드도 같은 키로 취급한다. */
public final class ItemKeys {
    static final List<Integer> DEFAULTS = List.of(KeyEvent.VK_1, KeyEvent.VK_2, KeyEvent.VK_3, KeyEvent.VK_4);
    private static final Path FILE = Path.of(System.getProperty("user.home"), ".waterbomb", "item-keys.txt");
    private ItemKeys() { }

    /** 설정창에서 누른 키를 저장할 코드로 바꾼다. 숫자패드와 키보드 위쪽의 같은 숫자는 한 단축키로 취급한다. */
    static int codeOf(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.VK_UNDEFINED) code = event.getExtendedKeyCode();
        return normalizeCode(code);
    }

    private static int normalizeCode(int code) {
        if (code >= KeyEvent.VK_NUMPAD0 && code <= KeyEvent.VK_NUMPAD9)
            return KeyEvent.VK_0 + code - KeyEvent.VK_NUMPAD0;
        return code;
    }

    /** 방향키와 스페이스는 이동·물폭탄 설치에 남겨 두고 나머지 인식 가능한 키를 설정 후보로 받는다. */
    static boolean available(int code) {
        return code > 0 && switch (code) {
            case KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT,
                    KeyEvent.VK_KP_UP, KeyEvent.VK_KP_DOWN, KeyEvent.VK_KP_LEFT,
                    KeyEvent.VK_KP_RIGHT, KeyEvent.VK_SPACE -> false;
            default -> true;
        };
    }

    /** 저장할 때와 다시 읽을 때 모두 숫자패드 1과 상단 1처럼 같은 동작을 하는 키의 중복을 검사한다. */
    static boolean valid(List<Integer> keys) {
        return keys.size() == DEFAULTS.size() && keys.stream().mapToInt(ItemKeys::normalizeCode).distinct().count() == keys.size()
                && keys.stream().allMatch(ItemKeys::available);
    }

    // 이전 버전의 두 저장 형식(QWE4, Ctrl,Alt,E,4)도 읽는다.
    private static int legacyCode(String key) {
        return switch (key) {
            case "Ctrl" -> KeyEvent.VK_CONTROL;
            case "Alt" -> KeyEvent.VK_ALT;
            case "Shift" -> KeyEvent.VK_SHIFT;
            default -> key.matches("[0-9A-Z]") ? key.charAt(0) : KeyEvent.VK_UNDEFINED;
        };
    }

    /** 설정창을 열거나 경기를 시작할 때 네 슬롯의 키를 읽는다. 파일이 없거나 값이 잘못됐으면 1~4를 사용한다. */
    static List<Integer> load() {
        try {
            String saved = Files.readString(FILE).strip();
            List<Integer> keys = saved.startsWith("codes=")
                    ? Arrays.stream(saved.substring(6).split(",", -1)).map(Integer::parseInt)
                            .map(ItemKeys::normalizeCode).toList()
                    : Arrays.stream(saved.contains(",") ? saved.split(",", -1) : saved.split(""))
                            .map(ItemKeys::legacyCode).toList();
            return valid(keys) ? keys : DEFAULTS;
        } catch (IOException | NumberFormatException invalid) {
            return DEFAULTS;
        }
    }

    /** 검증한 단축키를 임시 파일에 모두 쓴 뒤 설정 파일을 교체해 저장 도중에 이전 설정이 잘리지 않게 한다. */
    static void save(List<Integer> keys) throws IOException {
        if (!valid(keys)) throw new IllegalArgumentException("Invalid item keys");
        Files.createDirectories(FILE.getParent());
        Path temp = Files.createTempFile(FILE.getParent(), "keys-", ".tmp");
        try {
            Files.writeString(temp, "codes=" + keys.stream().map(ItemKeys::normalizeCode)
                    .map(String::valueOf).collect(Collectors.joining(",")));
            try {
                Files.move(temp, FILE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** 클릭한 칸에서만 다음 키를 받는다. 다른 칸을 클릭하면 원래 키를 유지한다. */
    static final class KeyField extends JButton {
        private int binding;
        private int captured;
        private boolean listening;

        KeyField(int initial) {
            setBinding(initial);
            setToolTipText("클릭한 다음 사용할 키를 누르세요 (방향키·스페이스 제외)");
            addActionListener(e -> {
                requestFocusInWindow();
                listening = true;
                setFocusTraversalKeysEnabled(false);
                setText("키를 누르세요");
            });
            addFocusListener(new FocusAdapter() {
                @Override public void focusLost(FocusEvent e) { setBinding(binding); }
            });
        }

        void setBinding(int key) {
            binding = key;
            listening = false;
            captured = KeyEvent.VK_UNDEFINED;
            setFocusTraversalKeysEnabled(true);
            setText(KeyEvent.getKeyText(key));
        }

        @Override protected void processKeyEvent(KeyEvent e) {
            if (!listening) {
                super.processKeyEvent(e);
                return;
            }
            int code = codeOf(e);
            if (e.getID() == KeyEvent.KEY_PRESSED && captured == KeyEvent.VK_UNDEFINED) {
                if (available(code)) {
                    captured = code;
                    setText(KeyEvent.getKeyText(code));
                } else {
                    setText("다른 키를 누르세요");
                }
            } else if (e.getID() == KeyEvent.KEY_RELEASED && captured != KeyEvent.VK_UNDEFINED && captured == code) {
                // Enter로 저장하거나 Esc로 창을 닫는 기본 동작까지 함께 실행되지 않게 손을 뗄 때 확정한다.
                setBinding(captured);
            }
            e.consume();
        }
    }

    /** 로비에서 네 슬롯의 키를 편집한다. 저장이 끝나면 다음 경기에서 MatchScreen이 설정을 읽는다. */
    public static void showSettings(Component parent) {
        JPanel form = new JPanel(new GridLayout(0, 2, 10, 6));
        List<KeyField> fields = new ArrayList<>();
        List<Integer> keys = load();
        for (ItemArt art : ItemArt.values()) {
            KeyField field = new KeyField(keys.get(art.key - 1));
            form.add(new JLabel(art.name, art.slotIcon, SwingConstants.LEFT));
            form.add(field);
            fields.add(field);
        }
        String[] options = {"저장", "기본값", "취소"};
        while (true) {
            int choice = JOptionPane.showOptionDialog(parent, form, "아이템 사용 키 설정",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (choice == 1) {
                for (int i = 0; i < fields.size(); i++)
                    fields.get(i).setBinding(DEFAULTS.get(i));
                continue;
            }
            if (choice != 0) return;
            List<Integer> selected = fields.stream().map(field -> field.binding).toList();
            if (valid(selected)) {
                try {
                    save(selected);
                } catch (IOException error) {
                    JOptionPane.showMessageDialog(parent, error.toString(), "Save error", JOptionPane.ERROR_MESSAGE);
                }
                return;
            }
            JOptionPane.showMessageDialog(parent, "아이템마다 다른 키를 골라 주세요.", "키 중복", JOptionPane.WARNING_MESSAGE);
        }
    }
}
