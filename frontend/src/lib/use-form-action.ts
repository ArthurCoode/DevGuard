"use client";

import { startTransition, type FormEvent } from "react";

/**
 * Sem o reset automático do React 19: o form.reset() nativo devolve cada <select> à opção de quando foi montado,
 * e não ao estado atual; com selects controlados, a tela mostraria uma coisa e o envio mandaria outra.
 */
export function submitWithoutReset(formAction: (formData: FormData) => void) {
  return (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const formData = new FormData(event.currentTarget);
    startTransition(() => formAction(formData));
  };
}
