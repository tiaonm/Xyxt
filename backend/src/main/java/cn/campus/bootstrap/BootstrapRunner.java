package cn.campus.bootstrap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(1)
public class BootstrapRunner implements ApplicationRunner {
    private final BootstrapService bootstrap;
    private final String username;
    private final String password;
    public BootstrapRunner(BootstrapService bootstrap, @Value("${campus.bootstrap.username}") String username,
                           @Value("${campus.bootstrap.password}") String password) {
        this.bootstrap = bootstrap; this.username = username; this.password = password;
    }
    @Override public void run(ApplicationArguments args) { bootstrap.initialize(username, password); }
}
