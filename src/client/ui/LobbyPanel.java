package client.ui;

import java.awt.BorderLayout;
import java.util.function.Consumer;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.util.List;
import javax.swing.*;

public class LobbyPanel extends JPanel {
    interface RoomListener {
        /** 사용자가 입력한 방 제목을 검사한 뒤 호출한다. MainFrame이 이 요청을 받아 서버로 보낸다. */
        void createRequested(String title);
        /** 선택한 방의 번호와 제목을 함께 전달한다. 같은 제목의 방도 번호로 구분한다. */
        void joinRequested(RoomSummary room);
        void quickJoinRequested(String fallbackTitle);
        void nicknameChangeRequested(String nickname);
    }

    final ChatPane chat;
    private final JLabel nicknameLabel = new JLabel();
    private final JList<String> onlineList = new JList<>();
    private final LobbyRooms rooms;
    private final JLabel onlineCount = new JLabel("0명", SwingConstants.RIGHT);

    /** MainFrame이 로비를 만들 때 방 목록과 버튼을 준비한다. 버튼의 결과는 RoomListener에 전달한다. */
    LobbyPanel(RoomListener listener, Consumer<String> sendChat, Consumer<RoomEmoji> sendEmoji) {
        setBackground(RoomStyle.NAVY);
        chat = new ChatPane("로비 채팅", sendChat, sendEmoji);
        setLayout(new BorderLayout(7, 7));
        setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        JPanel sidebar = new JPanel(new BorderLayout(0, 8));
        sidebar.setOpaque(false);
        sidebar.setPreferredSize(new Dimension(180, 0));
        JPanel profile = RoomStyle.section("내 닉네임");
        nicknameLabel.setForeground(RoomStyle.NAVY);
        nicknameLabel.setFont(nicknameLabel.getFont().deriveFont(Font.BOLD, 16f));
        nicknameLabel.putClientProperty("html.disable", true);
        profile.add(nicknameLabel, BorderLayout.CENTER);
        JButton edit = new JButton("수정");
        edit.setToolTipText("닉네임 변경");
        edit.addActionListener(event -> requestNicknameChange(listener));
        profile.add(edit, BorderLayout.EAST);
        edit.setToolTipText("서버에서 닉네임 변경을 지원하면 사용할 수 있습니다.");
        profile.add(edit, BorderLayout.EAST);
        sidebar.add(profile, BorderLayout.NORTH);

        onlineList.setBackground(Color.WHITE);
        JPanel people = RoomStyle.section("로비 접속자");
        people.add(onlineCount, BorderLayout.NORTH);
        onlineList.setFixedCellHeight(28);
        onlineList.setSelectionBackground(RoomStyle.SKY);
        onlineList.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 4));
        people.add(new JScrollPane(onlineList), BorderLayout.CENTER);

        sidebar.add(people, BorderLayout.CENTER);
        add(sidebar, BorderLayout.WEST);

        rooms = new LobbyRooms(listener, () -> requestCreate(listener));
        add(rooms, BorderLayout.CENTER);
        JPanel chatSection = RoomStyle.section("로비 채팅");
        chatSection.add(chat);
        chatSection.setPreferredSize(new Dimension(0, 148));
        add(chatSection, BorderLayout.SOUTH);

    }

    /** 방 만들기 버튼에서 호출한다. 입력 취소와 사용할 수 없는 제목을 걸러낸 다음 생성 요청을 넘긴다. */
    private void requestCreate(RoomListener listener) {
        String input = JOptionPane.showInputDialog(this, "방 제목을 입력해 주세요.",
                "방 만들기", JOptionPane.QUESTION_MESSAGE);
        if (input == null) {
            return;
        }
        String title = input.strip();
        // 콜론과 쉼표는 방 목록에서 필드와 방을 구분하는 문자다.
        if (title.isEmpty() || title.contains(":") || title.contains(",")) {
            JOptionPane.showMessageDialog(this, "방 제목을 입력하고 콜론과 쉼표는 제외해 주세요.");
            return;
        }
        listener.createRequested(title);
    }

    /** 수정 버튼에서 호출한다. 취소, 빈 값, 구분자 문자를 걸러낸 뒤 변경 요청을 넘긴다. */
    private void requestNicknameChange(RoomListener listener) {
        String input = JOptionPane.showInputDialog(this, "새 닉네임을 입력해 주세요. (최대12자)", nicknameLabel.getText());
        if(input == null) return;
        String nickname = input.strip();
        if(nickname.isEmpty() || nickname.length() > 12 || nickname.contains("|") || nickname.contains(":") || nickname.contains(",")) {
            JOptionPane.showMessageDialog(this, "닉네임은 1~12자이며 | : , 는 사용할 수 없습니다.");
            return;
        }
        listener.nicknameChangeRequested(nickname);
    }

    /** 닉네임 변경이 승인되면 표시만 바꾼다. 로그인 때 쓰는 setNickname()과 달리 채팅 기록을 지우지 않는다. */
    void showNickname(String nickname){
        nicknameLabel.setText(nickname);
    }

    /** 로그인이 승인되면 MainFrame이 호출해 이 로비를 사용하는 사람의 닉네임을 표시한다. */
    public void setNickname(String nickname) {
        chat.clear();
        nicknameLabel.setText(nickname);
        setOnlineUsers(List.of());
    }

    /** 서버가 알려 준 현재 로비의 닉네임으로 교체해 방에 들어갔거나 접속을 종료한 사람도 반영한다. */
    void setOnlineUsers(List<String> names) {
        onlineCount.setText(names.size() + "명");
        onlineList.setListData(names.toArray(String[]::new));
    }

    /** 로그인 직후 방 목록 응답을 기다릴 때 호출한다. 응답을 받기 전과 방이 실제로 없는 경우를 구분한다. */
    public void showLoading() {
        rooms.showLoading();
    }

    void setRequestPending(boolean pending) {
        rooms.setRequestPending(pending);
    }

    void setRooms(List<RoomSummary> latest) {
        rooms.setRooms(latest);
    }
}
