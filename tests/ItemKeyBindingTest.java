package client.game;

import common.model.ArenaMap;
import common.model.Direction;
import common.model.ItemType;
import common.model.PlayerState;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import static java.awt.event.KeyEvent.*;

public final class ItemKeyBindingTest {
    private static final Map<ItemType, Integer> STOCK = Map.of(
            ItemType.INVISIBILITY, 2, ItemType.LENS, 2, ItemType.NEEDLE, 2, ItemType.DART, 2);
    private static final GameBoard INITIAL = GameBoard.parse(
            String.join("", ArenaMap.FROST.rows()) + "|1:40:40,2:520:440");

    public static void main(String[] args) throws Exception {
        Path profile = Files.createTempDirectory("waterbomb-key-test-");
        Path settings = profile.resolve(".waterbomb");
        Path file = settings.resolve("item-keys.txt");
        String originalHome = System.getProperty("user.home");
        System.setProperty("user.home", profile.toString());
        try {
            check(ItemKeys.load().equals(List.of(VK_1, VK_2, VK_3, VK_4)), "A new profile uses the default keys");
            check(!ItemKeys.valid(List.of(VK_1, VK_NUMPAD1, VK_3, VK_4)), "Digit and keypad alias count as a duplicate");
            check(!ItemKeys.valid(List.of(VK_LEFT, VK_SPACE, VK_Q, VK_E)), "Movement and bomb keys stay reserved");
            SwingUtilities.invokeAndWait(ItemKeyBindingTest::verifyMatchBindings);
        } finally {
            System.setProperty("user.home", originalHome);
            Files.deleteIfExists(file);
            Files.deleteIfExists(settings);
            Files.deleteIfExists(profile);
        }
        System.out.println("Item key binding tests passed: saved remapping, numeric aliases, modifiers and match state.");
    }

    private static void verifyMatchBindings() {
        List<ItemType> used = new ArrayList<>();
        List<Direction> movement = new ArrayList<>();
        List<Boolean> bombs = new ArrayList<>();
        GamePanel board = new GamePanel(movement::add, () -> bombs.add(true));
        MatchScreen match = new MatchScreen(board, () -> {}, used::add);

        match.start(INITIAL, 1, Map.of());
        match.updateInventory(STOCK, false, false);
        key(board, VK_1, 0, true);
        key(board, VK_1, 0, true);
        key(board, VK_NUMPAD1, 0, false);
        check(used.isEmpty(), "Keypad release cannot complete a press on the main keyboard");
        key(board, VK_1, 0, false);
        tap(board, VK_NUMPAD1);
        check(used.equals(List.of(ItemType.INVISIBILITY, ItemType.INVISIBILITY)),
                "Both digit keys work, once per press and release");

        List<Integer> remapped = List.of(VK_Q, VK_CONTROL, VK_TAB, VK_ALT);
        try {
            ItemKeys.save(remapped);
        } catch (java.io.IOException failure) {
            throw new AssertionError(failure);
        }
        check(ItemKeys.load().equals(remapped), "The custom keys are stored for later rounds");

        match.start(INITIAL, 1, Map.of());
        match.updateInventory(STOCK, false, false);
        used.clear();
        check(!key(board, VK_1, 0, true) && !key(board, VK_NUMPAD1, 0, true), "The old digit and alias are gone");
        check(!board.getFocusTraversalKeysEnabled(), "Bound Tab stays on the game board");
        check(hasLabel(match, "Q  투명화") && hasLabel(match, getKeyText(VK_TAB) + "  바늘"),
                "The inventory displays the same keys that the game uses");

        tap(board, VK_Q);
        key(board, VK_CONTROL, InputEvent.CTRL_DOWN_MASK, true);
        key(board, VK_CONTROL, InputEvent.CTRL_DOWN_MASK, true);
        key(board, VK_UP, InputEvent.CTRL_DOWN_MASK, true);
        key(board, VK_UP, InputEvent.CTRL_DOWN_MASK, false);
        key(board, VK_SPACE, InputEvent.CTRL_DOWN_MASK, true);
        key(board, VK_SPACE, InputEvent.CTRL_DOWN_MASK, false);
        key(board, VK_CONTROL, 0, false);
        tap(board, VK_TAB);
        check(used.equals(List.of(ItemType.INVISIBILITY, ItemType.LENS)), "Custom keys respect repeat and item state");
        check(movement.equals(List.of(Direction.UP, Direction.STOP)) && bombs.size() == 1,
                "Holding a modifier item key still allows movement and bomb placement");

        match.updateState(new GameBoard.State(List.of(new GameBoard.Player(1, 40, 40, PlayerState.TRAPPED),
                INITIAL.players().get(1)), List.of()));
        tap(board, VK_TAB);
        key(board, VK_ALT, InputEvent.ALT_DOWN_MASK, true);
        key(board, VK_ALT, 0, false);
        check(used.equals(List.of(ItemType.INVISIBILITY, ItemType.LENS, ItemType.NEEDLE)),
                "The mapped needle works while trapped and dart stays blocked");

        match.updateState(new GameBoard.State(INITIAL.players(), List.of()));
        key(board, VK_ALT, InputEvent.ALT_DOWN_MASK, true);
        check(used.get(used.size() - 1) == ItemType.DART, "The mapped dart fires on press");
        key(board, VK_ALT, 0, false);
        match.finish("WIN:2");
        tap(board, VK_Q);
        check(used.size() == 4, "The result screen cannot send item input");
    }

    private static boolean hasLabel(Container container, String prefix) {
        for (Component component : container.getComponents()) {
            if (component instanceof JLabel label && label.getText() != null && label.getText().startsWith(prefix)) {
                return true;
            }
            if (component instanceof Container child && hasLabel(child, prefix)) return true;
        }
        return false;
    }

    private static void tap(GamePanel board, int code) {
        key(board, code, 0, true);
        key(board, code, 0, false);
    }

    private static boolean key(GamePanel board, int code, int modifiers, boolean pressed) {
        KeyEvent event = new KeyEvent(board, pressed ? KEY_PRESSED : KEY_RELEASED,
                System.currentTimeMillis(), modifiers, code, CHAR_UNDEFINED);
        return board.processKeyBinding(KeyStroke.getKeyStrokeForEvent(event), event, JComponent.WHEN_FOCUSED, pressed);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
