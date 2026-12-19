package com.suncare.clinic.modules.account.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class PasswordResetMailer {
    private final ObjectProvider<JavaMailSender> senders;
    private final String host, from, username, password;

    public PasswordResetMailer(ObjectProvider<JavaMailSender> senders,
            @Value("${spring.mail.host:}") String host, @Value("${suncare.account.mail-from:}") String from,
            @Value("${spring.mail.username:}") String username, @Value("${spring.mail.password:}") String password) {
        this.senders=senders; this.host=host; this.from=from; this.username=username; this.password=password;
    }

    public boolean available() {
        return !host.isBlank() && !from.isBlank() && !username.isBlank() && !password.isBlank() && senders.getIfAvailable()!=null;
    }

    public void send(String destination,String otp) {
        var message=new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(destination);
        message.setSubject("Suncare Clinic - Mã khôi phục mật khẩu");
        message.setText("Mã xác nhận của bạn: "+otp+"\n\nMã có hiệu lực 10 phút và chỉ dùng một lần. "
                +"Không chia sẻ mã này với người khác. Nếu không yêu cầu đổi mật khẩu, hãy bỏ qua email này.");
        senders.getObject().send(message);
    }
}
