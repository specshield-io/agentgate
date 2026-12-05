package com.specshield.agentgate.auth.users;

import com.specshield.agentgate.auth.config.AuthProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

/** The demo personas as users, with bcrypt password hashes. The plain password is only shown on the login page. */
@Configuration(proxyBeanMethods = false)
public class DemoUsersConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(AuthProperties properties) {
        BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
        String hash = "{bcrypt}" + bcrypt.encode(properties.demoPassword());
        InMemoryUserDetailsManager users = new InMemoryUserDetailsManager();
        DemoPersonas.ALL.forEach(p -> users.createUser(
                User.withUsername(p.username()).password(hash).roles(p.role()).build()));
        return users;
    }
}
