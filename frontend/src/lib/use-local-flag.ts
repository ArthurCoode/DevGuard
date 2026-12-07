"use client";

import { useSyncExternalStore } from "react";

/**
 * Pequenas preferências de tela guardadas no navegador ("já escondi a ajuda
 * de Operações", "recolhi o guia deste projeto").
 *
 * Por que localStorage e não o banco? É conforto, não dado importante: se a
 * pessoa trocar de computador e ver a ajuda de novo, nada de ruim acontece.
 * Uma tabela + endpoint para isso seria complexidade sem retorno.
 *
 * Por que useSyncExternalStore? É o jeito oficial de o React ler algo que
 * vive FORA dele sem descompasso. No servidor não existe localStorage, então
 * o "retrato do servidor" é null: quem usa o hook não desenha nada até o
 * navegador assumir. Assim o HTML do servidor e o do navegador nunca
 * discordam (erro de hidratação).
 */

const CHANGE_EVENT = "devguard:local-flag";

function read(storageKey: string): string {
  // localStorage pode lançar erro (modo privado, bloqueio de cookies).
  try {
    return window.localStorage.getItem(storageKey) ?? "";
  } catch {
    return "";
  }
}

function subscribe(onChange: () => void) {
  // "storage" avisa as OUTRAS abas do navegador; o evento próprio avisa esta.
  window.addEventListener("storage", onChange);
  window.addEventListener(CHANGE_EVENT, onChange);
  return () => {
    window.removeEventListener("storage", onChange);
    window.removeEventListener(CHANGE_EVENT, onChange);
  };
}

/**
 * Um conjunto de "chaves ligadas" guardado como texto "a,b,c" numa chave
 * do localStorage. Devolve null enquanto ainda não sabemos (servidor).
 */
export function useLocalFlag(storageKey: string, flag: string): [boolean | null, (on: boolean) => void] {
  const raw = useSyncExternalStore(subscribe, () => read(storageKey), () => null);
  const value = raw === null ? null : raw.split(",").includes(flag);

  function set(on: boolean) {
    const flags = new Set(read(storageKey).split(",").filter(Boolean));
    if (on) flags.add(flag);
    else flags.delete(flag);
    try {
      window.localStorage.setItem(storageKey, [...flags].join(","));
    } catch {
      // sem armazenamento: vale só até recarregar a página
    }
    window.dispatchEvent(new Event(CHANGE_EVENT));
  }

  return [value, set];
}
