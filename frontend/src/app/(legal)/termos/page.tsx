import type { Metadata } from "next";

export const metadata: Metadata = { title: "Termos de Uso" };

export default function TermsPage() {
  return (
    <>
      <h1>Termos de Uso</h1>
      <p>Última atualização: [DATA]. Fornecedor: [RAZÃO SOCIAL], CNPJ [NÚMERO], [ENDEREÇO] (&quot;DevGuard&quot;).</p>

      <h2>1. O serviço</h2>
      <p>
        A DevGuard ajuda times de software a descobrir por que algo quebrou: recebe eventos dos seus sistemas, confere dados
        entre bancos, analisa mudanças de código (Pull Requests) e agrupa os sinais em problemas com um diagnóstico.
      </p>

      <h2>2. Conta e acesso</h2>
      <ul>
        <li>Você precisa informar um e-mail válido e manter sua senha em segredo.</li>
        <li>Quem cria uma organização é o dono dela e responde pelas pessoas que convida.</li>
        <li>Chaves de API e segredos de integração dão acesso aos dados da organização: guarde-os como senhas.</li>
      </ul>

      <h2>3. Seus dados e os dados dos seus clientes</h2>
      <p>
        Os eventos, tabelas e metadados que a sua organização envia continuam sendo da sua organização. Para esses dados, a
        sua organização é a <strong>controladora</strong> e a DevGuard atua como <strong>operadora</strong> (LGPD, art. 5º),
        tratando-os só para prestar o serviço. Não envie dados pessoais sensíveis nem dados que você não tenha base legal para
        compartilhar.
      </p>

      <h2>4. Uso aceitável</h2>
      <ul>
        <li>Não use a DevGuard para atacar, sobrecarregar ou acessar sistemas sem autorização.</li>
        <li>Respeite os limites de envio: excesso de eventos recebe a resposta 429 e deve ser reenviado depois.</li>
        <li>Não tente acessar dados de outras organizações.</li>
      </ul>

      <h2>5. Planos e limites</h2>
      <p>
        Cada organização tem um plano (Gratuito, Pro ou Business) com limites de projetos e de pessoas. Preços, cobrança e
        reajuste: [A DEFINIR].
      </p>

      <h2>6. Disponibilidade</h2>
      <p>
        Trabalhamos para manter o serviço no ar, mas ele é oferecido &quot;como está&quot;, sem garantia de disponibilidade
        contínua. [NÍVEL DE SERVIÇO (SLA), SE HOUVER].
      </p>

      <h2>7. Responsabilidade</h2>
      <p>
        A DevGuard aponta hipóteses e riscos para apoiar a sua decisão; ela não substitui revisão de código, testes nem o
        julgamento do seu time. [LIMITAÇÃO DE RESPONSABILIDADE A SER DEFINIDA COM O JURÍDICO].
      </p>

      <h2>8. Encerramento</h2>
      <p>
        Você pode excluir sua conta a qualquer momento em Minha conta. Podemos suspender contas que violem estes termos, com
        aviso prévio sempre que possível.
      </p>

      <h2>9. Lei e foro</h2>
      <p>Estes termos seguem a lei brasileira. Foro: [COMARCA].</p>
    </>
  );
}
