package cn.campus.bootstrap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Profile("demo")
@ConditionalOnProperty(name="campus.demo.enabled",havingValue="true")
@Order(2)
public class DemoRunner implements ApplicationRunner {
    private final DemoSeeder seeder;
    private final String password;
    public DemoRunner(DemoSeeder seeder,@Value("${campus.demo.password}") String password) { this.seeder=seeder; this.password=password; }
    @Override public void run(ApplicationArguments args) { seeder.seed(password); }
}
