package dev.pppp.security;

import dev.pppp.model.Role;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.TerminalLogins;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * "Authorization: Bearer {token}" from the terminal client (TerminalLogins) signs in that request only (nothing is
 * kept in a session), the WebSocket handshakes included. The allowlist is read every time, so a ban, removal or role
 * change applies at once. Not a bean: SecurityConfig puts it in the chain, so the servlet container does not add it twice.
 */
class BearerTokenFilter extends OncePerRequestFilter {
    private final TerminalLogins logins;
    private final AllowlistService allowlist;

    BearerTokenFilter(TerminalLogins logins, AllowlistService allowlist) {
        this.logins = logins;
        this.allowlist = allowlist;
    }

    static boolean hasBearer(HttpServletRequest req) {
        String header = req.getHeader("Authorization");
        return header != null && header.startsWith("Bearer ");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (hasBearer(req)) {
            String user = logins.userOf(req.getHeader("Authorization").substring(7).strip());
            Role role = user == null ? null : allowlist.role(user);
            if (role != null && !allowlist.isBanned(user)) {
                List<GrantedAuthority> roles = new ArrayList<>(List.of(new SimpleGrantedAuthority("ROLE_PLAYER")));
                if (role == Role.ADMIN) roles.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, roles));
                SecurityContextHolder.setContext(context);
            }
        }
        chain.doFilter(req, res);
    }
}
