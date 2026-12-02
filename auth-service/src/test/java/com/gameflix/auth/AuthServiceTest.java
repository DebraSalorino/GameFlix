package com.gameflix.auth;

import com.gameflix.auth.dto.LoginRequest;
import com.gameflix.auth.dto.RegisterRequest;
import com.gameflix.auth.dto.TokenResponse;
import com.gameflix.auth.dto.UserResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for AuthService (Module 6: Backend Testing with JUnit).
 *
 * These are UNIT tests: they check the service's own logic and nothing else.
 * The three things AuthService depends on (the repository, the password encoder
 * and the token service) are replaced with Mockito "mocks": stand-in objects that
 * return whatever the test tells them to. Because nothing here talks to MySQL or
 * starts Spring, these tests run without a database and without Docker.
 *
 * (AuthApiTests is different: it starts the whole application against real MySQL.
 * That is an integration test. Both kinds are kept.)
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects below
// before each test, and fails a test that sets up a mock answer it never uses.
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    /** What the fake password encoder returns for every "hash this" call. */
    private static final String FAKE_HASH = "{bcrypt}fake-hash-for-tests";

    // @Mock: Mockito builds a stand-in for this type. Its methods do nothing and
    // return empty values unless a test says otherwise with when(...).thenReturn(...).
    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TokenService tokenService;

    /** The real class under test, built by hand from the three mocks. */
    private AuthService authService;

    /**
     * Runs before every test. AuthService's constructor hashes one random string
     * (the "dummy hash" used when a login names an unknown email), so the fake
     * encoder must be told what to return before the service is created.
     */
    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn(FAKE_HASH);
        authService = new AuthService(userRepository, passwordEncoder, tokenService);
    }

    /**
     * Rule tested: registration stores the email trimmed and in lower case, and
     * stores the password HASH, never the password itself.
     * Expects: the User handed to the repository has the cleaned email and the hash.
     */
    @Test
    void register_normalizesEmail_andStoresHashInsteadOfPassword() {
        // The fake repository hands back the same User it was asked to save.
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        RegisterRequest request =
                new RegisterRequest("debra_s", "  Debra@Example.COM ", "correct-horse-battery");

        UserResponse response = authService.register(request);

        // ArgumentCaptor: grabs the User object that AuthService passed to the repository,
        // so the test can look at exactly what would have been written to the database.
        ArgumentCaptor<User> savedUser = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(savedUser.capture());
        assertEquals("debra@example.com", savedUser.getValue().getEmail());
        assertEquals(FAKE_HASH, savedUser.getValue().getPassword());
        // SECURITY: the plaintext password must never be what gets stored.
        assertNotEquals("correct-horse-battery", savedUser.getValue().getPassword());
        assertEquals("debra@example.com", response.email());
        assertEquals("USER", response.role());
    }

    /**
     * Rule tested: a correct email and password returns the token made by TokenService.
     * Expects: the exact TokenResponse object the token service produced.
     */
    @Test
    void login_correctPassword_returnsTokenFromTokenService() {
        User storedUser = new User("debra_s", "debra@example.com", FAKE_HASH);
        TokenResponse expectedToken = new TokenResponse("fake.jwt.value", "Bearer", 900);
        when(userRepository.findByEmail("debra@example.com")).thenReturn(Optional.of(storedUser));
        when(passwordEncoder.matches("correct-horse-battery", FAKE_HASH)).thenReturn(true);
        when(tokenService.createToken(storedUser)).thenReturn(expectedToken);

        // Mixed-case email with spaces: login must find the account anyway.
        TokenResponse actualToken =
                authService.login(new LoginRequest(" Debra@Example.com ", "correct-horse-battery"));

        assertSame(expectedToken, actualToken);
    }

    /**
     * EDGE CASE. Rule tested: a wrong password is refused and no token is created.
     * Expects: InvalidCredentialsException with the generic message, and
     * TokenService.createToken is never called.
     */
    @Test
    void login_wrongPassword_throwsGenericError_andCreatesNoToken() {
        User storedUser = new User("debra_s", "debra@example.com", FAKE_HASH);
        when(userRepository.findByEmail("debra@example.com")).thenReturn(Optional.of(storedUser));
        when(passwordEncoder.matches("wrong-password-123", FAKE_HASH)).thenReturn(false);

        InvalidCredentialsException error = assertThrows(
                InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("debra@example.com", "wrong-password-123")));

        assertEquals("Invalid email or password", error.getMessage());
        // SECURITY: a failed login must never reach the code that issues tokens.
        verify(tokenService, never()).createToken(any(User.class));
    }

    /**
     * EDGE CASE. Rule tested: an unknown email gets the SAME error as a wrong password,
     * and the service still runs one hash comparison (against the dummy hash) so the
     * response time does not reveal which emails are registered.
     * Expects: the same exception and message as the wrong-password test, one call to
     * passwordEncoder.matches with the dummy hash, and no token.
     */
    @Test
    void login_unknownEmail_throwsSameError_andStillRunsOneHashCheck() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        InvalidCredentialsException error = assertThrows(
                InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("nobody@example.com", "any-password-123")));

        assertEquals("Invalid email or password", error.getMessage());
        // SECURITY: the dummy hash is whatever the encoder returned in setUp().
        verify(passwordEncoder).matches("any-password-123", FAKE_HASH);
        verify(tokenService, never()).createToken(any(User.class));
    }

    /**
     * EDGE CASE. Rule tested: looking up a user id that does not exist returns an
     * empty result instead of throwing.
     * Expects: Optional.empty().
     */
    @Test
    void findUserById_unknownId_returnsEmpty() {
        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        Optional<UserResponse> result = authService.findUserById(999L);

        assertTrue(result.isEmpty());
    }
}
