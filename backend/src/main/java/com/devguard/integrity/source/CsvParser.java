package com.devguard.integrity.source;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Leitor de CSV (RFC 4180) feito à mão. Por que não "split(',')"?
 * Porque CSV de verdade tem:
 *   - vírgula DENTRO de aspas:  "Silva, João",42
 *   - aspas escapadas dobradas: "Ele disse ""oi"""
 *   - quebra de linha dentro de aspas (endereços, observações);
 *   - ";" como separador — o Excel em português gera assim!
 *   - BOM (um caractere invisível) no início, também cortesia do Excel.
 * Um split ingênuo quebra em todos esses casos.
 *
 * Por que não uma biblioteca (Apache Commons CSV, OpenCSV)? Seria uma escolha
 * perfeitamente válida. Aqui o parser é pequeno, sem dependência nova, e
 * dá para entender cada linha — ótimo para estudar uma máquina de estados.
 *
 * Classe pura: recebe texto, devolve linhas. Testada sem banco nem HTTP.
 */
public final class CsvParser {

    public static final int MAX_ROWS = 50_000;
    public static final int MAX_COLUMNS = 100;
    public static final int MAX_HEADER_LENGTH = 120;

    public static final class CsvException extends RuntimeException {
        public CsvException(String message) {
            super(message);
        }
    }

    /** Resultado: cabeçalho + linhas como mapa coluna -> valor (na ordem das colunas). */
    public record ParsedCsv(char delimiter, List<String> columns, List<Map<String, String>> rows) {
    }

    private CsvParser() {
    }

    /**
     * Bytes -> texto. O Excel brasileiro costuma salvar CSV em Windows-1252,
     * não em UTF-8; lido como UTF-8, "situação" viraria "situa��o".
     * Tentamos UTF-8 em modo ESTRITO (qualquer byte inválido = erro); se
     * falhar, o arquivo quase certamente é Windows-1252.
     */
    public static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    public static ParsedCsv parse(String content) {
        if (content == null || content.isBlank()) {
            throw new CsvException("O arquivo está vazio.");
        }
        if (content.charAt(0) == '﻿') {
            content = content.substring(1); // BOM do Excel
        }
        char delimiter = detectDelimiter(content);
        List<List<String>> records = tokenize(content, delimiter);

        List<String> header = records.getFirst().stream().map(String::trim).toList();
        validateHeader(header);

        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 1; i < records.size(); i++) {
            List<String> record = records.get(i);
            if (record.size() == 1 && record.getFirst().isBlank()) {
                continue; // linha em branco (comum no fim do arquivo)
            }
            if (record.size() != header.size()) {
                throw new CsvException("Linha " + (i + 1) + ": esperava " + header.size() + " colunas e encontrou "
                        + record.size() + ".");
            }
            if (rows.size() == MAX_ROWS) {
                throw new CsvException("O arquivo passa de " + MAX_ROWS + " linhas.");
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int c = 0; c < header.size(); c++) {
                row.put(header.get(c), record.get(c));
            }
            rows.add(row);
        }
        return new ParsedCsv(delimiter, header, rows);
    }

    /**
     * Olha só a 1ª linha (o cabeçalho), FORA de aspas: o separador mais
     * frequente entre ';', ',' e TAB vence. Empate ou nenhum: vírgula.
     */
    static char detectDelimiter(String content) {
        int semicolons = 0;
        int commas = 0;
        int tabs = 0;
        boolean quoted = false;
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted && (c == '\n' || c == '\r')) {
                break;
            } else if (!quoted) {
                if (c == ';') semicolons++;
                else if (c == ',') commas++;
                else if (c == '\t') tabs++;
            }
        }
        if (semicolons > commas && semicolons >= tabs) return ';';
        if (tabs > commas && tabs > semicolons) return '\t';
        return ',';
    }

    /**
     * Máquina de estados: percorre caractere a caractere sabendo se está
     * DENTRO ou FORA de aspas. Dentro, separador e quebra de linha são texto.
     */
    static List<List<String>> tokenize(String content, char delimiter) {
        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean fieldWasQuoted = false;
        int line = 1;

        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < content.length() && content.charAt(i + 1) == '"') {
                        field.append('"'); // "" dentro de aspas = uma aspa
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    if (c == '\n') line++;
                    field.append(c);
                }
            } else if (c == '"') {
                if (!field.isEmpty()) {
                    throw new CsvException("Linha " + line + ": aspas no meio de um campo sem aspas.");
                }
                quoted = true;
                fieldWasQuoted = true;
            } else if (c == delimiter) {
                record.add(fieldWasQuoted ? field.toString() : field.toString().trim());
                field.setLength(0);
                fieldWasQuoted = false;
                checkColumns(record, line);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < content.length() && content.charAt(i + 1) == '\n') {
                    i++; // \r\n (Windows) conta como UMA quebra
                }
                record.add(fieldWasQuoted ? field.toString() : field.toString().trim());
                records.add(record);
                record = new ArrayList<>();
                field.setLength(0);
                fieldWasQuoted = false;
                line++;
            } else {
                if (fieldWasQuoted && !Character.isWhitespace(c)) {
                    throw new CsvException("Linha " + line + ": texto depois de fechar as aspas.");
                }
                if (!fieldWasQuoted) field.append(c);
            }
        }
        if (quoted) {
            throw new CsvException("Aspas abertas e nunca fechadas (começando perto da linha " + line + ").");
        }
        if (!field.isEmpty() || !record.isEmpty() || fieldWasQuoted) {
            record.add(fieldWasQuoted ? field.toString() : field.toString().trim());
            records.add(record);
        }
        if (records.isEmpty()) {
            throw new CsvException("O arquivo está vazio.");
        }
        return records;
    }

    private static void checkColumns(List<String> record, int line) {
        if (record.size() >= MAX_COLUMNS) {
            throw new CsvException("Linha " + line + ": mais de " + MAX_COLUMNS + " colunas.");
        }
    }

    private static void validateHeader(List<String> header) {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < header.size(); i++) {
            String column = header.get(i);
            if (column.isEmpty()) {
                throw new CsvException("Cabeçalho: a coluna " + (i + 1) + " está sem nome.");
            }
            if (column.length() > MAX_HEADER_LENGTH) {
                throw new CsvException("Cabeçalho: o nome da coluna " + (i + 1) + " é longo demais.");
            }
            if (!seen.add(column)) {
                throw new CsvException("Cabeçalho: a coluna '" + column + "' aparece mais de uma vez.");
            }
        }
    }
}
