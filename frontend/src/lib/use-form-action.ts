"use client";

import { startTransition, type FormEvent } from "react";

/**
 * Envia o formulário para uma action SEM o reset automático do React 19.
 *
 * O PROBLEMA: com <form action={...}>, o React chama form.reset() quando a
 * action termina. O reset nativo devolve cada <select> à opção marcada quando
 * ele foi MONTADO — e não ao valor atual do estado. Num formulário com selects
 * controlados (tipo da regra, unidade do prazo), a tela mostra uma coisa e o
 * envio seguinte manda outra.
 *
 * A SOLUÇÃO: interceptar o submit, montar o FormData e chamar a action dentro
 * de uma transição. Sem reset; o estado do React continua sendo a verdade.
 * (Custo: este formulário precisa de JavaScript — o que ele já precisava, por
 * ter campos dinâmicos.)
 */
export function submitWithoutReset(formAction: (formData: FormData) => void) {
  return (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const formData = new FormData(event.currentTarget);
    startTransition(() => formAction(formData));
  };
}
