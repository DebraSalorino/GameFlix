package com.gameflix.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Creates the one administrator account at startup.
 *
 * <p>Where it sits: Spring runs it once, after the application has started and before it
 * serves requests in earnest. It uses {@link UserRepository} directly; no controller is involved.
 *
 * <p>Satisfies docs/SPEC.md section 5 ("Administrator": if {@code ADMIN_EMAIL} and
 * {@code ADMIN_PASSWORD} are both set and no user has that email, create one with role ADMIN and
 * username {@code admin}) and section 4 ("one DataSeeder class per service"), M-07.
 */
// @Component: Spring creates one instance of this class. Because it is an ApplicationRunner,
// Spring also calls its run() method once the application has started.
@Component
public class DataSeeder implements ApplicationRunner {

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ProfileService profileService;
    private final String adminEmail;
    private final String adminPassword;

    /**
     * @param userRepository  reads and writes users
     * @param passwordEncoder the bcrypt encoder, so the admin password is hashed like any other
     * @param profileService  gives the administrator a first profile, like every account (run 09)
     * @param adminEmail      from {@code gameflix.admin.email} (the ADMIN_EMAIL variable); blank if unset
     * @param adminPassword   from {@code gameflix.admin.password} (ADMIN_PASSWORD); blank if unset
     */
    // @Value: copies a property from application.properties into the parameter.
    public DataSeeder(UserRepository userRepository,
                      PasswordEncoder passwordEncoder,
                      ProfileService profileService,
                      @Value("${gameflix.admin.email}") String adminEmail,
                      @Value("${gameflix.admin.password}") String adminPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.profileService = profileService;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    /**
     * Creates the administrator if both settings are present and no account has that email yet.
     *
     * @param args the command-line arguments (not used)
     */
    @Override
    public void run(ApplicationArguments args) {
        // Both values must be set; otherwise there is nothing to create (for example in CI).
        if (adminEmail.isBlank() || adminPassword.isBlank()) {
            log.info("ADMIN_EMAIL or ADMIN_PASSWORD not set; no administrator account created.");
            return;
        }

        // Store the email in the same normalized form as every registration (AuthService).
        String normalizedEmail = adminEmail.trim().toLowerCase(Locale.ROOT);

        // Do nothing on later starts: the administrator already exists.
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            return;
        }

        // SECURITY: the password is hashed with bcrypt like every other password, and neither the
        // password nor the email is written to the log.
        String passwordHash = passwordEncoder.encode(adminPassword);
        User admin = new User("admin", normalizedEmail, passwordHash, "US", Role.ADMIN);
        User savedAdmin = userRepository.saveAndFlush(admin);
        // Every account has at least one profile (docs/SPEC-R2.md section 4.4).
        profileService.createDefault(savedAdmin);
        log.info("Administrator account created.");
    }
}
