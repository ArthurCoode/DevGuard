package com.devguard.change;

import com.devguard.change.ChangeRepository.PullRequestRow;
import com.devguard.change.ChangeRiskEngine.Assessment;
import com.devguard.change.ChangeRiskEngine.Facts;
import com.devguard.change.ChangeRiskEngine.FileChange;
import com.devguard.change.GitHubClient.GitHubException;
import com.devguard.change.GitHubWebhookService.FilesRequested;
import com.devguard.shared.security.SecretCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/**
 * Busca os arquivos do PR no GitHub depois do commit, numa thread virtual: o webhook responde na hora
 * (o GitHub desiste em 10 s) e uma falha aqui só deixa o risco calculado pelos totais.
 */
@Component
public class PullRequestFilesFetcher {

    private static final Logger log = LoggerFactory.getLogger(PullRequestFilesFetcher.class);

    private final ChangeRepository repository;
    private final GitHubClient github;
    private final SecretCipher cipher;

    public PullRequestFilesFetcher(ChangeRepository repository, GitHubClient github, SecretCipher cipher) {
        this.repository = repository;
        this.github = github;
        this.cipher = cipher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onFilesRequested(FilesRequested event) {
        Thread.ofVirtual().name("github-files-" + event.number()).start(() -> fetch(event));
    }

    void fetch(FilesRequested event) {
        try {
            String tokenCipher = repository.findIntegration(event.projectId())
                    .map(ChangeRepository.IntegrationRow::tokenCipher).orElse(null);
            if (tokenCipher == null) {
                return;
            }
            String token = cipher.decrypt(tokenCipher, GitHubIntegrationService.tokenContext(event.projectId()));
            List<FileChange> files = github.pullRequestFiles(event.repository(), event.number(), token);

            PullRequestRow pr = repository.findPullRequest(event.projectId(), event.repository(), event.number())
                    .orElse(null);
            if (pr == null) {
                return;
            }
            Assessment risk = ChangeRiskEngine.assess(
                    new Facts(pr.additions(), pr.deletions(), pr.changedFiles(), files));
            if (!repository.saveFiles(event.pullRequestId(), event.headSha(), files, risk)) {
                log.debug("PR #{} mudou de commit durante a busca: a próxima entrega recalcula.", event.number());
            }
        } catch (GitHubException e) {
            log.warn("PR #{} de {}: arquivos não buscados ({}). O risco fica pelos totais.", event.number(),
                    event.repository(), e.getMessage());
        } catch (RuntimeException e) {
            log.error("PR #{} de {}: erro ao buscar arquivos.", event.number(), event.repository(), e);
        }
    }
}
