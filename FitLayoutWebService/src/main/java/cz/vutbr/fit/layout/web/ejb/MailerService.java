/**
 * MailerService.java
 *
 * Created on 5. 10. 2021, 20:07:22 by burgetr
 */
package cz.vutbr.fit.layout.web.ejb;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cz.vutbr.fit.layout.web.data.RepositoryInfo;
import cz.vutbr.fit.layout.web.data.UserInfo;


/**
 * 
 * @author burgetr
 */
@RequestScoped
public class MailerService
{
    @Inject
    @ConfigProperty(name = "fitlayout.smtp.host", defaultValue = "localhost")
    String smtpHost;
    
    @Inject
    @ConfigProperty(name = "fitlayout.smtp.port", defaultValue = "25")
    String smtpPort;
    
    @Inject
    @ConfigProperty(name = "fitlayout.smtp.username")
    Optional<String> smtpUsername;
    
    @Inject
    @ConfigProperty(name = "fitlayout.smtp.password")
    Optional<String> smtpPassword;
    
    /**
     * Connection security: {@code none}, {@code ssl} (implicit TLS, typically port 465)
     * or {@code starttls} (upgrade a plain connection, typically port 587).
     * When not set, SSL is used when authentication is configured, none otherwise.
     */
    @Inject
    @ConfigProperty(name = "fitlayout.smtp.security")
    Optional<String> smtpSecurity;

    @Inject
    @ConfigProperty(name = "fitlayout.mail.sender")
    String fromEmail;

    @Inject
    @ConfigProperty(name = "fitlayout.repository.url")
    String repoUrl;
    
    @Inject
    @ConfigProperty(name = "fitlayout.product", defaultValue = "FitLayout")
    String productName;
    

    public void sendRepositoryInfo(String email, List<RepositoryInfo> list) throws MessagingException
    {
        final String subject = productName + " repository list";
        String message = 
                "Dear " + productName + " user,\n\n" +
                "someone (probably you) has requested a list of " + productName + " repositories associated\n" +
                "with your e-mail address. We provide the list below:\n\n";
        
        for (RepositoryInfo item : list)
        {
            message += repoUrl + item.getId() + '\n';
            if (item.getDescription() != null && !item.getDescription().isEmpty())
                message += item.getDescription() + '\n';
            if (item.getOwner() != null && !UserInfo.ANONYMOUS_USER.equals(item.getOwner()))
                message += "(requires sing in as " + item.getOwner() + ")\n";
            message += '\n';
        }
        
        message += "\nBest regards\n" + 
                "Your " + productName + " team";
        sendEmail(email, subject, message);
    }
    
    public void sendEmail(String toEmail, String subject, String text) throws MessagingException
    {
        final Message msg = new MimeMessage(createSession());
        msg.setFrom(new InternetAddress(fromEmail));
        InternetAddress[] toAddresses = { new InternetAddress(toEmail) };
        msg.setRecipients(Message.RecipientType.TO, toAddresses);
        msg.setSubject(subject);
        msg.setSentDate(new Date());
        msg.setText(text);
        Transport.send(msg);
    }
    
    private Session createSession() throws MessagingException
    {
        Authenticator authenticator = null;
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.host", smtpHost);
        properties.setProperty("mail.smtp.port", smtpPort.trim());

        final boolean useAuth = smtpUsername.isPresent() && smtpPassword.isPresent();
        // legacy default: SSL whenever authentication is used
        final String security = smtpSecurity.map(s -> s.trim().toLowerCase()).orElse(useAuth ? "ssl" : "none");
        switch (security)
        {
            case "none":
                break;
            case "ssl":
                properties.setProperty("mail.smtp.ssl.enable", "true");
                properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
                break;
            case "starttls":
                properties.setProperty("mail.smtp.starttls.enable", "true");
                properties.setProperty("mail.smtp.starttls.required", "true");
                properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
                break;
            default:
                throw new MessagingException("Invalid fitlayout.smtp.security value: '" + security
                        + "' (expected none, ssl or starttls)");
        }

        properties.setProperty("mail.smtp.auth", String.valueOf(useAuth));
        if (useAuth)
        {
            authenticator = new Authenticator() {
                private PasswordAuthentication pa = new PasswordAuthentication(smtpUsername.get(), smtpPassword.get());
                @Override
                public PasswordAuthentication getPasswordAuthentication() {
                    return pa;
                }
            };
        }
        Session session = Session.getInstance(properties, authenticator);
        return session;
    }
    
}
