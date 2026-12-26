package com.disaster.alert.alertapi.domain.event.comparison;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 호출 한 번마다 한 줄을 바로 적는다. 도중에 멈춰도 다시 돌리면 적힌 쌍은 건너뛰어 요금을 두 번 내지 않는다.
 * <p>파일: {@code <폴더>/<역할>_<모델>_run<N>.jsonl}
 */
public class ResultStore {

    public record Row(String id, Answer answer, String raw, long inputTokens, long outputTokens,
                      boolean temperatureOmitted, String promptHash) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final Path directory;

    public ResultStore(Path directory) {
        this.directory = directory;
    }

    private Path file(Role role, String model, int run) {
        return directory.resolve(role.name().toLowerCase() + "_" + model + "_run" + run + ".jsonl");
    }

    public Map<String, Row> read(Role role, String model, int run) throws IOException {
        Map<String, Row> rows = new LinkedHashMap<>();
        Path file = file(role, model, run);
        if (Files.exists(file)) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                Row row = MAPPER.readValue(line, Row.class);
                rows.put(row.id(), row);
            }
        }
        return rows;
    }

    public void append(Role role, String model, int run, Row row) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(file(role, model, run), MAPPER.writeValueAsString(row) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    /** 프롬프트가 바뀐 옛 결과를 이어 쓰지 않게 하는 지문. */
    public static String hash(String prompt) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(prompt.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
