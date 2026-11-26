package id.artivisi.tawqi;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class TawqiApplicationTests {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
    }

    /** Spring Boot's default in-memory user would log a generated password at startup. */
    @Test
    void noDefaultInMemoryUser() {
        assertThat(context.getBeanNamesForType(UserDetailsService.class)).isEmpty();
    }
}
