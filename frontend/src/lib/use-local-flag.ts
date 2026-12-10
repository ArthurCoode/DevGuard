"use client";

import { useSyncExternalStore } from "react";

/**
 * localStorage e não o banco: é conforto, não dado importante.
 * useSyncExternalStore com retrato do servidor null: nada é desenhado até o navegador assumir,
 * então o HTML do servidor e o do navegador nunca discordam (erro de hidratação).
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
  // "storage" avisa as outras abas; o evento próprio avisa esta.
  window.addEventListener("storage", onChange);
  window.addEventListener(CHANGE_EVENT, onChange);
  return () => {
    window.removeEventListener("storage", onChange);
    window.removeEventListener(CHANGE_EVENT, onChange);
  };
}

/** Devolve null enquanto ainda não se sabe (no servidor). */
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
