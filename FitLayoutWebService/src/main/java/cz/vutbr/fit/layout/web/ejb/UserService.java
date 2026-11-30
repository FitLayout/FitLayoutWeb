/**
 * UserService.java
 *
 * Created on 2. 5. 2021, 10:34:36 by burgetr
 */
package cz.vutbr.fit.layout.web.ejb;

import java.security.Principal;
import java.util.Set;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.jwt.JsonWebToken;

import cz.vutbr.fit.layout.web.data.UserInfo;

/**
 * 
 * @author burgetr
 */
@RequestScoped
public class UserService
{
    @Inject
    private HttpServletRequest request;
    
    @Inject
    private Instance<JsonWebToken> tokenInstance;
    
    private JsonWebToken token;
    
    @Inject
    private StorageService storage;

    @Inject
    @ConfigProperty(name = "fitlayout.auth.guestEnabled", defaultValue = "false")
    boolean anonymousEnabled;
    
    private UserInfo user;
    
    @PostConstruct
    public void init()
    {
        final Principal principal = request.getUserPrincipal();
        if (principal instanceof JsonWebToken jwt)
            token = jwt; // MP-JWT authenticated request
        else if (!UserInfo.isAnonymousPrincipal(principal))
            token = tokenInstance.get(); // authenticated but the principal is not the JWT itself
        user = new UserInfo(principal, token);
    }
    
    public boolean isAuthorized()
    {
        if (storage.isSingleMode())
            return true; // no authorization is required when the storage is in sigle mode
        else if (anonymousEnabled)
            return true; // multi mode but guest user is used when authorization is missing
        else
            return !user.isAnonymous(); // no guest users allowed
    }
    
    public UserInfo getUser()
    {
        return user;
    }
    
    public Set<String> getGroups()
    {
        if (!user.isAnonymous() && token != null)
            return token.getGroups();
        else
            return Set.of();
    }
    
}
