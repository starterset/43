package am.mghon._43;

import am.mghon._43.staff.StaffOperatorCommand;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.util.Arrays;

@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("staff")) {
            try (var context = new SpringApplicationBuilder(Application.class)
                    .web(WebApplicationType.NONE).run()) {
                context.getBean(StaffOperatorCommand.class)
                        .execute(Arrays.copyOfRange(args, 1, args.length), System.console());
            }
        } else {
            SpringApplication.run(Application.class, args);
        }
    }
}
