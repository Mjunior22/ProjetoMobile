package game;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;

@SpringBootApplication
@EnableWebSocket
public class App {
    public static void main(String[] args) {
        SpringApplication.run(App.class, args);
    }

    @Bean
    WebSocketConfigurer sockets(AccountStore store,
            @Value("${game.idle.normal:1.0}") double normal,
            @Value("${game.idle.vip:1.5}") double vip) {
        // Origem liberada apenas para desenvolvimento
        return registry -> registry.addHandler(new GameHandler(store, normal, vip), "/game").setAllowedOrigins("*");
    }
}
