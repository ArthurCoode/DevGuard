package com.devguard.change;

import com.devguard.change.ChangeRiskEngine.FileChange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * GET /repos/{dono}/{repo}/pulls/{n}/files, 100 por página. Para em MAX_PAGES: o próprio GitHub só lista
 * até 3000 arquivos, e para o risco os primeiros 300 já dizem o suficiente.
 */
@Component
public class HttpGitHubClient implements GitHubClient {

    static final int MAX_PAGES = 3;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper objectMapper;
    private final String apiUrl;

    public HttpGitHubClient(ObjectMapper objectMapper,
                            @Value("${devguard.github.api-url:https://api.github.com}") String apiUrl) {
        this.objectMapper = objectMapper;
        this.apiUrl = apiUrl.replaceAll("/$", "");
    }

    @Override
    public List<FileChange> pullRequestFiles(String repository, int number, String accessToken) {
        List<FileChange> files = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            URI uri = URI.create(apiUrl + "/repos/" + repository + "/pulls/" + number + "/files?per_page=100&page=" + page);
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "DevGuard")
                    .header("Authorization", "Bearer " + accessToken)
                    .GET()
                    .build();
            HttpResponse<String> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                throw new GitHubException("Não foi possível falar com o GitHub: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GitHubException("Busca interrompida.");
            }
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new GitHubException("O GitHub recusou o token (" + response.statusCode() + ").");
            }
            if (response.statusCode() == 404) {
                throw new GitHubException("Repositório ou PR não encontrado para este token.");
            }
            if (response.statusCode() != 200) {
                throw new GitHubException("O GitHub respondeu " + response.statusCode() + ".");
            }
            JsonNode items = objectMapper.readTree(response.body());
            for (JsonNode item : items) {
                files.add(new FileChange(item.path("filename").asString(""), item.path("status").asString("modified"),
                        item.path("additions").asInt(0), item.path("deletions").asInt(0)));
            }
            if (items.size() < 100) {
                break;
            }
        }
        return files;
    }
}
