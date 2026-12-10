import type { Metadata } from "next";

export const metadata: Metadata = { title: "Política de Privacidade" };

export default function PrivacyPage() {
  return (
    <>
      <h1>Política de Privacidade</h1>
      <p>
        Última atualização: [DATA]. Controladora: [RAZÃO SOCIAL], CNPJ [NÚMERO]. Encarregado (DPO): [NOME], [E-MAIL].
      </p>

      <h2>1. Quais dados pessoais tratamos</h2>
      <ul>
        <li>
          <strong>Conta:</strong> nome, e-mail e senha (guardada só como hash bcrypt, nunca em texto).
        </li>
        <li>
          <strong>Acesso e segurança:</strong> endereço IP, navegador e aparelho de cada sessão, e o histórico do que você fez
          em cada organização (auditoria).
        </li>
        <li>
          <strong>Integrações:</strong> o nome de usuário do GitHub de quem abriu cada Pull Request. O código não é lido nem
          guardado: só os nomes e tamanhos dos arquivos alterados.
        </li>
        <li>
          <strong>Dados enviados pela sua organização</strong> (eventos, tabelas conferidas): tratados por conta da sua
          organização, que é a controladora deles (ver Termos de Uso, item 3).
        </li>
      </ul>

      <h2>2. Para que e com qual base legal (LGPD, art. 7º)</h2>
      <ul>
        <li>Criar e manter a sua conta e prestar o serviço: execução de contrato (inciso V).</li>
        <li>Segurança, prevenção de fraude e auditoria: legítimo interesse (inciso IX).</li>
        <li>E-mails de conta e alertas: execução de contrato (inciso V).</li>
        <li>Guarda de registros de acesso: cumprimento de obrigação legal (inciso II; Marco Civil da Internet, art. 15).</li>
      </ul>

      <h2>3. Com quem compartilhamos</h2>
      <p>
        Só com fornecedores necessários para o serviço funcionar, como hospedagem ([PROVEDOR]) e envio de e-mail
        ([PROVEDOR]). Não vendemos dados. [TRANSFERÊNCIA INTERNACIONAL, SE OS SERVIDORES FICAREM FORA DO BRASIL].
      </p>

      <h2>4. Por quanto tempo guardamos</h2>
      <ul>
        <li>Eventos e operações: 90 dias depois do último evento. Eventos rejeitados: 30 dias.</li>
        <li>Sessões: até 30 dias depois de vencerem. Links de recuperação de senha e de confirmação: 7 dias depois de vencerem.</li>
        <li>Conta: até você excluí-la. Ao excluir, o histórico das organizações com outras pessoas fica sem o seu nome e IP.</li>
      </ul>

      <h2>5. Seus direitos (LGPD, art. 18)</h2>
      <ul>
        <li>
          <strong>Acesso e portabilidade:</strong> em Minha conta, botão &quot;Baixar meus dados&quot;.
        </li>
        <li>
          <strong>Correção:</strong> fale com [E-MAIL DO ENCARREGADO].
        </li>
        <li>
          <strong>Eliminação:</strong> em Minha conta, &quot;Excluir conta&quot;. É imediato e definitivo.
        </li>
        <li>
          <strong>Informação, revogação e oposição:</strong> fale com [E-MAIL DO ENCARREGADO]. Você também pode reclamar na
          ANPD.
        </li>
      </ul>

      <h2>6. Segurança</h2>
      <p>
        Senhas com bcrypt, conexões por HTTPS, segredos de integração cifrados (AES-256-GCM), sessões revogáveis e registro de
        auditoria. Em caso de incidente de segurança que possa causar risco relevante, avisaremos você e a ANPD.
      </p>

      <h2>7. Cookies</h2>
      <p>
        Usamos só cookies essenciais, para manter você conectado (httpOnly, não acessíveis por scripts). Não usamos cookies de
        publicidade nem de rastreamento.
      </p>

      <h2>8. Mudanças</h2>
      <p>Se esta política mudar de forma relevante, avisaremos por e-mail antes de a mudança valer.</p>
    </>
  );
}
