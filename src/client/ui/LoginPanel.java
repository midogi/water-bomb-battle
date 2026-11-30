package client.ui;

import client.resource.GameImages;
import common.Constants;
import common.protocol.RequestText;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import javax.swing.JPanel;
import javax.swing.BorderFactory;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;    
import java.awt.event.ActionListener;  
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTextField;

// 닉네임을 입력받고, 유효한 닉네임을 바깥에 전달하는 화면이다.
public class LoginPanel extends CoastPanel {

    // LoginPanel은 입력 검사까지만 맡는다. MainFrame이 이 리스너를 구현해 실제 접속을 시작한다.
    public interface LoginListener {
        /** 입력 검사를 통과한 닉네임을 MainFrame에 전달하는 약속이다. 버튼 클릭과 Enter 입력이 모두 여기로 이어진다. */
        void loginRequested(String host, int port, String nickname);
    }

    // 입력칸을 필드로 두면 아래의 내부 리스너에서도 입력값을 읽을 수 있다.
    private final JTextField nicknameField = new JTextField(16);
    private final JTextField hostField = new JTextField(Constants.DEFAULT_HOST, 14);
    private final JTextField portField = new JTextField(Integer.toString(Constants.PORT), 5);
    private final JButton enterButton = new JButton("입장");

    private final LoginListener loginListener;

    /** 로그인 입력칸과 버튼을 만들고 같은 입력 검사 동작을 연결한다. 결과는 전달받은 LoginListener에 알린다. */
    public LoginPanel(LoginListener loginListener) {
        super(GameImages.load("login-harbor.jpg"));
        this.loginListener = loginListener;
        setLayout(new GridBagLayout());

        // 배경과 입력 요소를 분리해 어떤 크기의 창에서도 글자와 입력칸이 선명하게 보이도록 한다.
        JPanel card = new JPanel(new GridBagLayout());
        card.setBackground(RoomStyle.SKY);
        card.setBorder(BorderFactory.createCompoundBorder(RoomStyle.edge(RoomStyle.LINE, 2, 12),
                BorderFactory.createEmptyBorder(8, 12, 10, 12)));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(4, 0, 4, 0);
        JLabel title = new JLabel("물폭탄 대전", JLabel.CENTER);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 30f));
        title.setForeground(RoomStyle.NAVY);
        card.add(title, gbc);
        gbc.gridy = 1;
        JLabel address = new JLabel("서버 주소");
        address.setLabelFor(hostField);
        address.setForeground(RoomStyle.NAVY);
        card.add(address, gbc);
        gbc.gridy = 2;
        JPanel endpoint = new JPanel(new BorderLayout(8, 0));
        endpoint.setOpaque(false);
        hostField.setBorder(RoomStyle.edge(RoomStyle.LINE, 1, 7));
        endpoint.add(hostField, BorderLayout.CENTER);
        JPanel port = new JPanel(new BorderLayout(4, 0));
        port.setOpaque(false);
        JLabel portLabel = new JLabel("포트");
        portLabel.setLabelFor(portField);
        portLabel.setForeground(RoomStyle.NAVY);
        portField.setBorder(RoomStyle.edge(RoomStyle.LINE, 1, 7));
        port.add(portLabel, BorderLayout.WEST);
        port.add(portField, BorderLayout.EAST);
        endpoint.add(port, BorderLayout.EAST);
        card.add(endpoint, gbc);
        gbc.gridy = 3;
        JLabel name = new JLabel("닉네임");
        name.setLabelFor(nicknameField);
        name.setForeground(RoomStyle.NAVY);
        card.add(name, gbc);
        gbc.gridy = 4;
        nicknameField.setBackground(Color.WHITE);
        nicknameField.setBorder(RoomStyle.edge(RoomStyle.LINE, 1, 7));
        card.add(nicknameField, gbc);
        gbc.gridy = 5;
        RoomStyle.button(enterButton, RoomStyle.GOLD, RoomStyle.NAVY);
        card.add(enterButton, gbc);
        add(card);

        LoginActionListener listener = new LoginActionListener();

        // 버튼을 클릭하거나 입력칸에서 Enter를 누르면
        // 같은 객체의 actionPerformed()가 실행된다.
        enterButton.addActionListener(listener);
        nicknameField.addActionListener(listener);
        hostField.addActionListener(listener);
        portField.addActionListener(listener);
    }

    /** MainFrame이 로그인 요청을 시작하거나 접속이 끝났을 때 호출해 입력칸과 버튼의 사용 가능 상태를 바꾼다. */
    public void setConnecting(boolean connecting) {
        hostField.setEnabled(!connecting);
        portField.setEnabled(!connecting);
        nicknameField.setEnabled(!connecting);
        enterButton.setEnabled(!connecting);
        enterButton.setText(connecting ? "접속 중…" : "입장");
    }

    // 내부 클래스 방식으로 이벤트 리스너를 정의한다.
    // LoginPanel 안에서만 사용하므로 private으로 둔다.
    private class LoginActionListener implements ActionListener {

        /** 입장 버튼 또는 Enter를 누르면 닉네임 양끝의 공백을 제거한다. 빈 이름이면 안내하고, 유효하면 로그인을 요청한다. */
        @Override
        public void actionPerformed(ActionEvent e) {
            String nickname = nicknameField.getText().strip();

            if (!RequestText.isNickname(nickname)) {
                JOptionPane.showMessageDialog(LoginPanel.this, "닉네임은 1~" + RequestText.MAX_NICKNAME_LENGTH
                        + "자로 입력하고 |, 콜론, 쉼표는 빼 주세요.");
                nicknameField.requestFocusInWindow();
                return;
            }
            String host = hostField.getText().strip();
            if (host.isEmpty()) {
                JOptionPane.showMessageDialog(LoginPanel.this, "서버 주소를 입력해 주세요.");
                hostField.requestFocusInWindow();
                return;
            }
            int port;
            try {
                port = Integer.parseInt(portField.getText().strip());
                if (port < 1 || port > 65535) throw new NumberFormatException();
            } catch (NumberFormatException invalidPort) {
                JOptionPane.showMessageDialog(LoginPanel.this, "포트는 1~65535 사이의 숫자를 입력해 주세요.");
                portField.requestFocusInWindow();
                return;
            }
            loginListener.loginRequested(host, port, nickname);
        }
    }
}
