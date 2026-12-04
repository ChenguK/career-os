import type { ButtonHTMLAttributes, ReactNode } from "react";

type Variant = "routine" | "destructive" | "high-risk" | "icon";

export default function LinkAction({
  variant = "routine",
  className = "",
  children,
  type = "button",
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; children: ReactNode }) {
  const classes = ["link-action", `link-action--${variant}`, className].filter(Boolean).join(" ");
  return (
    <button type={type} className={classes} {...props}>
      {children}
    </button>
  );
}
