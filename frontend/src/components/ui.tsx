import {
  useId,
  type ButtonHTMLAttributes,
  type InputHTMLAttributes,
  type ReactNode,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from "react";

/**
 * Componentes visuais básicos, feitos à mão com Tailwind.
 *
 * Por que não shadcn/ui ou MUI agora? Para o começo, poucos componentes
 * simples bastam, e você enxerga exatamente o que cada classe faz. Quando a
 * interface crescer (tabelas com ordenação, diálogos, menus), vale trazer
 * uma biblioteca de componentes acessíveis.
 */

export function cn(...classes: Array<string | false | null | undefined>): string {
  return classes.filter(Boolean).join(" ");
}

type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: "primary" | "secondary" | "ghost" | "danger";
};

/**
 * As classes do botão numa função: um <Link> que PARECE botão (ex.: "Nova regra"
 * leva a outra página) usa exatamente o mesmo visual, sem copiar classes —
 * cópias ficam para trás quando o estilo muda.
 */
export function buttonClasses(variant: NonNullable<ButtonProps["variant"]> = "primary", className?: string) {
  return cn(
    // h-10 (40px): alvo de clique confortável, inclusive no celular.
    "inline-flex h-10 items-center justify-center gap-2 rounded-lg px-4 text-sm font-semibold transition-colors",
    "disabled:cursor-not-allowed disabled:opacity-50",
    variant === "primary" && "bg-accent text-accent-ink shadow-sm shadow-black/30 hover:bg-accent-strong",
    variant === "secondary" && "border border-line-strong bg-surface-2 text-ink hover:border-muted hover:bg-surface",
    variant === "ghost" && "font-medium text-muted hover:bg-surface-2 hover:text-ink",
    variant === "danger" && "border border-danger/50 text-danger hover:bg-danger/10",
    className,
  );
}

export function Button({ variant = "primary", className, ...props }: ButtonProps) {
  return <button className={buttonClasses(variant, className)} {...props} />;
}

type FieldProps = InputHTMLAttributes<HTMLInputElement> & {
  label: string;
  name: string;
  error?: string;
  hint?: string;
};

/**
 * Label + input + mensagem de erro, ligados por id (leitores de tela anunciam o erro).
 *
 * O id vem do useId(), e não do "name": o Next 16 mantém a página anterior
 * montada (escondida) para preservar o estado ao voltar. Se dois formulários
 * tivessem um campo id="name", o <label> poderia apontar para o campo da
 * página escondida. useId gera um id único por campo.
 */
export function Field({ label, name, error, hint, className, id, ...props }: FieldProps) {
  const generatedId = useId();
  const inputId = id ?? `${name}-${generatedId}`;
  const errorId = `${inputId}-error`;
  return (
    <div className={cn("flex flex-col gap-1.5", className)}>
      <label htmlFor={inputId} className="text-sm font-medium text-ink">
        {label}
      </label>
      <input
        id={inputId}
        name={name}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? errorId : undefined}
        className={cn(
          "h-11 rounded-lg border bg-field px-3 text-[15px] text-ink placeholder:text-faint/80",
          "outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent/25",
          error ? "border-danger" : "border-line-strong",
        )}
        {...props}
      />
      {error ? (
        <p id={errorId} className="text-xs text-danger">
          {error}
        </p>
      ) : hint ? (
        <p className="text-xs text-faint">{hint}</p>
      ) : null}
    </div>
  );
}

type SelectFieldProps = SelectHTMLAttributes<HTMLSelectElement> & { label: string; name: string; error?: string };

/** O mesmo que Field, para <select>. */
export function SelectField({ label, name, error, className, children, ...props }: SelectFieldProps) {
  const id = `${name}-${useId()}`;
  return (
    <div className={cn("flex flex-col gap-1.5", className)}>
      <label htmlFor={id} className="text-sm font-medium text-ink">
        {label}
      </label>
      <select
        id={id}
        name={name}
        aria-invalid={error ? true : undefined}
        className={cn(
          "h-11 rounded-lg border bg-field px-2.5 text-[15px] text-ink outline-none focus:border-accent focus:ring-2 focus:ring-accent/25",
          error ? "border-danger" : "border-line-strong",
        )}
        {...props}
      >
        {children}
      </select>
      {error ? <p className="text-xs text-danger">{error}</p> : null}
    </div>
  );
}

type TextAreaFieldProps = TextareaHTMLAttributes<HTMLTextAreaElement> & {
  label: string;
  name: string;
  error?: string;
  hint?: string;
};

export function TextAreaField({ label, name, error, hint, className, ...props }: TextAreaFieldProps) {
  const id = `${name}-${useId()}`;
  return (
    <div className={cn("flex flex-col gap-1.5", className)}>
      <label htmlFor={id} className="text-sm font-medium text-ink">
        {label}
      </label>
      <textarea
        id={id}
        name={name}
        aria-invalid={error ? true : undefined}
        className={cn(
          "min-h-24 rounded-lg border bg-field px-3 py-2.5 text-[15px] text-ink placeholder:text-faint/80 outline-none focus:border-accent focus:ring-2 focus:ring-accent/25",
          error ? "border-danger" : "border-line-strong",
        )}
        {...props}
      />
      {error ? <p className="text-xs text-danger">{error}</p> : hint ? <p className="text-xs text-faint">{hint}</p> : null}
    </div>
  );
}

export function Card({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cn("rounded-xl border border-line bg-surface shadow-sm shadow-black/20", className)}>{children}</div>;
}

export function Alert({ children, tone = "danger" }: { children: ReactNode; tone?: "danger" | "success" }) {
  return (
    <div
      role="alert"
      className={cn(
        "rounded-lg border px-3.5 py-2.5 text-sm",
        tone === "danger" && "border-danger/40 bg-danger/10 text-danger",
        tone === "success" && "border-success/40 bg-success/10 text-success",
      )}
    >
      {children}
    </div>
  );
}

export function Badge({ children, tone = "neutral" }: { children: ReactNode; tone?: "neutral" | "accent" | "danger" }) {
  return (
    <span
      className={cn(
        "inline-flex items-center rounded px-1.5 py-0.5 text-xs font-medium",
        tone === "neutral" && "bg-surface-2 text-muted",
        tone === "accent" && "bg-accent/15 text-link",
        tone === "danger" && "bg-danger/15 text-danger",
      )}
    >
      {children}
    </span>
  );
}

/**
 * TELA VAZIA que ensina. Uma lista vazia é o primeiro contato da pessoa com
 * a funcionalidade — o pior momento para "Nenhum item." seco. A receita:
 * 1) o que vai aparecer aqui (título), 2) por que ainda não apareceu e um
 * exemplo concreto (texto), 3) o próximo passo, como botão (ação).
 */
export function EmptyState({
  icon,
  title,
  children,
  action,
}: {
  icon: ReactNode;
  title: string;
  children?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <Card className="flex flex-col items-center gap-2 px-6 py-12 text-center">
      <div className="mb-1 flex h-12 w-12 items-center justify-center rounded-full bg-surface-2 text-faint [&>svg]:h-6 [&>svg]:w-6">
        {icon}
      </div>
      <p className="text-base font-semibold text-ink-strong">{title}</p>
      {children ? <div className="max-w-md text-[15px] text-muted">{children}</div> : null}
      {action ? <div className="mt-3">{action}</div> : null}
    </Card>
  );
}

/** Bloco cinza pulsante: o "esqueleto" que aparece enquanto os dados chegam. */
export function Skeleton({ className }: { className?: string }) {
  return <div className={cn("animate-pulse rounded-md bg-surface-2", className)} />;
}

export function PageHeader({ title, description, actions }: { title: string; description?: string; actions?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">{title}</h1>
        {description ? <p className="mt-1.5 max-w-2xl text-[15px] text-muted">{description}</p> : null}
      </div>
      {actions}
    </div>
  );
}

export function Logo({ className }: { className?: string }) {
  return (
    <span className={cn("inline-flex items-center gap-2 font-semibold tracking-tight", className)}>
      <svg viewBox="0 0 24 24" className="h-6 w-6 text-accent" aria-hidden="true">
        <path
          fill="currentColor"
          d="M12 2 4 5v6.09c0 5.05 3.41 9.76 8 10.91 4.59-1.15 8-5.86 8-10.91V5l-8-3Zm-1.2 14.2-3.5-3.5 1.4-1.4 2.1 2.1 4.9-4.9 1.4 1.4-6.3 6.3Z"
        />
      </svg>
      DevGuard
    </span>
  );
}
