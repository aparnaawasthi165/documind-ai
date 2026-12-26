package ai.documind;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class ApiController {
    record Login(String email, String password) {}
    record Question(String question) {}

    private final RagService rag;
    private final JdbcClient db;
    private final JwtEncoder jwt;
    private final BCryptPasswordEncoder passwords;
    private final ObjectMapper json;

    ApiController(RagService rag, JdbcClient db, JwtEncoder jwt, BCryptPasswordEncoder passwords, ObjectMapper json) {
        this.rag = rag; this.db = db; this.jwt = jwt; this.passwords = passwords; this.json = json;
    }

    @PostMapping("/auth/register")
    Map<String, String> register(@RequestBody Login in) {
        if ("false".equals(System.getenv("ALLOW_SIGNUP")))
            throw new IllegalArgumentException("Sign-up is closed");
        String email = email(in);
        if (!email.contains("@") || in.password() == null || in.password().length() < 8 || in.password().getBytes().length > 72)
            throw new IllegalArgumentException("Enter a valid email and a password of 8 to 72 characters");
        long id = db.sql("INSERT INTO app_user(email, password_hash) VALUES (?,?) ON CONFLICT DO NOTHING RETURNING id")
            .params(email, passwords.encode(in.password())).query(Long.class).optional()
            .orElseThrow(() -> new IllegalArgumentException("That email is already registered"));
        return token(id);
    }

    @PostMapping("/auth/login")
    Map<String, String> login(@RequestBody Login in) {
        var row = db.sql("SELECT id, password_hash FROM app_user WHERE email = ?").param(email(in)).query().listOfRows();
        if (row.isEmpty() || in.password() == null || !passwords.matches(in.password(), (String) row.get(0).get("password_hash")))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong email or password");
        return token((Long) row.get(0).get("id"));
    }

    private static String email(Login in) { return String.valueOf(in.email()).strip().toLowerCase(); }

    private Map<String, String> token(long id) {
        var claims = JwtClaimsSet.builder().subject(Long.toString(id)).expiresAt(Instant.now().plusSeconds(8 * 3600)).build();
        var params = JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims);
        return Map.of("token", jwt.encode(params).getTokenValue());
    }

    private static long uid(Jwt j) { return Long.parseLong(j.getSubject()); }

    @PostMapping("/documents")
    void upload(@AuthenticationPrincipal Jwt j, @RequestParam("file") MultipartFile file) throws IOException {
        rag.ingest(uid(j), String.valueOf(file.getOriginalFilename()), file.getBytes());
    }

    @GetMapping("/documents")
    List<Map<String, Object>> documents(@AuthenticationPrincipal Jwt j) {
        return db.sql("SELECT id, name, size_bytes, status, error, uploaded_at FROM document WHERE user_id = ? ORDER BY id DESC")
            .param(uid(j)).query().listOfRows();
    }

    @DeleteMapping("/documents/{id}")
    void deleteDocument(@AuthenticationPrincipal Jwt j, @PathVariable long id) {
        db.sql("DELETE FROM document WHERE id = ? AND user_id = ?").params(id, uid(j)).update();
    }

    @GetMapping("/chats")
    List<Map<String, Object>> chats(@AuthenticationPrincipal Jwt j) {
        return db.sql("SELECT id, title FROM conversation WHERE user_id = ? ORDER BY id DESC").param(uid(j)).query().listOfRows();
    }

    @PostMapping("/chats")
    Map<String, Object> newChat(@AuthenticationPrincipal Jwt j) {
        return db.sql("INSERT INTO conversation(user_id) VALUES (?) RETURNING id, title").param(uid(j)).query().singleRow();
    }

    @DeleteMapping("/chats/{id}")
    void deleteChat(@AuthenticationPrincipal Jwt j, @PathVariable long id) {
        db.sql("DELETE FROM conversation WHERE id = ? AND user_id = ?").params(id, uid(j)).update();
    }

    private void own(Jwt j, long chat) {
        if (db.sql("SELECT id FROM conversation WHERE id = ? AND user_id = ?").params(chat, uid(j)).query(Long.class).optional().isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @GetMapping("/chats/{id}/messages")
    List<Map<String, Object>> messages(@AuthenticationPrincipal Jwt j, @PathVariable long id) {
        own(j, id);
        return db.sql("SELECT role, content, sources FROM message WHERE conversation_id = ? ORDER BY id").param(id).query().listOfRows();
    }

    @PostMapping("/chats/{id}/messages")
    void ask(@AuthenticationPrincipal Jwt j, @PathVariable long id, @RequestBody Question q) throws JsonProcessingException {
        own(j, id);
        if (q.question() == null || q.question().isBlank() || q.question().length() > 2000)
            throw new IllegalArgumentException("Question must be 1 to 2000 characters");
        String previous = db.sql("SELECT content FROM message WHERE conversation_id = ? AND role = 'user' ORDER BY id DESC LIMIT 1")
            .param(id).query(String.class).optional().orElse("");
        var answer = rag.ask(uid(j), previous, q.question());
        String insert = "INSERT INTO message(conversation_id, role, content, sources) VALUES (?,?,?,?)";
        db.sql(insert).params(id, "user", q.question(), "[]").update();
        db.sql(insert).params(id, "assistant", answer.answer(), json.writeValueAsString(answer.sources())).update();
        db.sql("UPDATE conversation SET title = left(?, 40) WHERE id = ? AND title = 'New chat'").params(q.question(), id).update();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail bad(IllegalArgumentException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage()); }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail status(ResponseStatusException e) { return e.getBody(); }
}
