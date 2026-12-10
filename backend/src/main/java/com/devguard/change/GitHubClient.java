package com.devguard.change;

import com.devguard.change.ChangeRiskEngine.FileChange;

import java.util.List;

/** Interface para os testes trocarem a chamada real ao GitHub por uma resposta fixa. */
public interface GitHubClient {

    /** Arquivos alterados no PR. Lança GitHubException se o GitHub recusar (token inválido, repositório errado). */
    List<FileChange> pullRequestFiles(String repository, int number, String accessToken);

    class GitHubException extends RuntimeException {
        public GitHubException(String message) {
            super(message);
        }
    }
}
