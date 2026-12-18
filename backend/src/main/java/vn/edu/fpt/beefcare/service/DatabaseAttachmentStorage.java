package vn.edu.fpt.beefcare.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Database-backed private attachment storage (PostgreSQL bytea / H2 blob).
 * Keeps uploaded photos and voucher documents durable across container redeploys without requiring a writable volume.
 */
@Component
@ConditionalOnProperty(name = "beefcare.attachments.storage", havingValue = "database")
public class DatabaseAttachmentStorage implements AttachmentStorage {

    private static final Pattern KEY = Pattern.compile("[a-f0-9]{2}/[a-f0-9-]{36}\\.(jpg|png|pdf)");

    private final JdbcTemplate jdbcTemplate;

    public DatabaseAttachmentStorage(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void store(String key, InputStream content) throws IOException {
        validateKey(key);
        byte[] bytes = content.readAllBytes();
        try {
            jdbcTemplate.update("DELETE FROM attachment_blob WHERE storage_key = ?", key);
            jdbcTemplate.update("INSERT INTO attachment_blob (storage_key, content) VALUES (?, ?)", key, bytes);
        } catch (DataAccessException error) {
            throw new IOException("Unable to persist attachment blob", error);
        }
    }

    @Override
    public InputStream open(String key) throws IOException {
        validateKey(key);
        try {
            List<byte[]> rows = jdbcTemplate.query(
                "SELECT content FROM attachment_blob WHERE storage_key = ?",
                (rs, rowNum) -> rs.getBytes("content"),
                key
            );
            if (rows.isEmpty() || rows.get(0) == null) {
                throw new NoSuchFileException(key);
            }
            return new ByteArrayInputStream(rows.get(0));
        } catch (DataAccessException error) {
            throw new IOException("Unable to read attachment blob", error);
        }
    }

    @Override
    public void delete(String key) throws IOException {
        validateKey(key);
        try {
            jdbcTemplate.update("DELETE FROM attachment_blob WHERE storage_key = ?", key);
        } catch (DataAccessException error) {
            throw new IOException("Unable to delete attachment blob", error);
        }
    }

    private static void validateKey(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw DomainException.invalid("attachmentKey");
        }
    }
}
