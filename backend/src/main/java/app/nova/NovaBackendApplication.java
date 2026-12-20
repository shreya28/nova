package app.nova;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class NovaBackendApplication {

    public static void main(String[] args) {
        // All server-side times are UTC; users' timezones are applied at the edges.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(NovaBackendApplication.class, args);
    }
}
