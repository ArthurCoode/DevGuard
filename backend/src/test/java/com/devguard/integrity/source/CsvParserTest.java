package com.devguard.integrity.source;

import com.devguard.integrity.source.CsvParser.CsvException;
import com.devguard.integrity.source.CsvParser.ParsedCsv;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvParserTest {

    @Test
    void lePontoEVirgulaDoExcelComBomEAcentos() {
        ParsedCsv csv = CsvParser.parse("﻿pedido_id;valor_total;situação\r\n1001;199,90;pago\r\n1002;50,00;pendente\r\n");

        assertEquals(';', csv.delimiter());
        assertEquals(List.of("pedido_id", "valor_total", "situação"), csv.columns());
        assertEquals(2, csv.rows().size());
        assertEquals("199,90", csv.rows().get(0).get("valor_total")); // a vírgula decimal NÃO quebra a coluna
        assertEquals("pendente", csv.rows().get(1).get("situação"));
    }

    @Test
    void campoEntreAspasPodeTerSeparadorAspasEQuebraDeLinha() {
        ParsedCsv csv = CsvParser.parse("""
                id,cliente,obs
                1,"Silva, João","disse ""ok""
                e saiu"
                2,Maria,
                """);

        assertEquals(2, csv.rows().size());
        assertEquals("Silva, João", csv.rows().get(0).get("cliente"));
        assertEquals("disse \"ok\"\ne saiu", csv.rows().get(0).get("obs"));
        assertEquals("", csv.rows().get(1).get("obs"));
    }

    @Test
    void detectaTabEVirgula() {
        assertEquals('\t', CsvParser.parse("a\tb\n1\t2").delimiter());
        assertEquals(',', CsvParser.parse("a,b\n1,2").delimiter());
        // Vírgulas DENTRO de aspas no cabeçalho não contam.
        assertEquals(';', CsvParser.parse("\"a,b,c\";d\n1;2").delimiter());
    }

    @Test
    void ignoraLinhasEmBrancoEEspacosForaDeAspas() {
        ParsedCsv csv = CsvParser.parse("id , nome\n 1 , Ana \n\n");
        assertEquals(List.of("id", "nome"), csv.columns());
        assertEquals("Ana", csv.rows().getFirst().get("nome"));
        assertEquals(1, csv.rows().size());
    }

    @Test
    void erroDizALinha() {
        CsvException error = assertThrows(CsvException.class, () -> CsvParser.parse("a,b\n1,2\n3\n"));
        assertTrue(error.getMessage().startsWith("Linha 3"), error.getMessage());
    }

    @Test
    void cabecalhoInvalido() {
        assertThrows(CsvException.class, () -> CsvParser.parse("id,id\n1,2"));
        assertThrows(CsvException.class, () -> CsvParser.parse("id,,nome\n1,2,3"));
        assertThrows(CsvException.class, () -> CsvParser.parse(""));
        assertThrows(CsvException.class, () -> CsvParser.parse("   "));
    }

    @Test
    void aspasMalFormadas() {
        assertThrows(CsvException.class, () -> CsvParser.parse("a,b\n\"aberta,2"));
        assertThrows(CsvException.class, () -> CsvParser.parse("a,b\nab\"c,2"));
        assertThrows(CsvException.class, () -> CsvParser.parse("a,b\n\"x\"y,2"));
    }

    @Test
    void decodificaUtf8EWindows1252DoExcel() throws Exception {
        String texto = "situação;ação";
        assertEquals(texto, CsvParser.decode(texto.getBytes("UTF-8")));
        assertEquals(texto, CsvParser.decode(texto.getBytes("windows-1252")));
    }

    @Test
    void apenasCabecalhoEValido() {
        ParsedCsv csv = CsvParser.parse("id,nome");
        assertEquals(0, csv.rows().size());
        assertEquals(2, csv.columns().size());
    }
}
