import { type FormEvent, type ReactNode, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import { AlertCircle, ArrowRight, Box, LoaderCircle } from "lucide-react";
import { daysUntil, money, type Item, type Meal, type Pantry } from "./api";
import { useWorkspace } from "./workspace";

export function PageHeading({ title, description, action }: { title: string; description: string; action?: ReactNode }) {
  return <div className="page-heading"><div><h1>{title}</h1><p>{description}</p></div>{action}</div>;
}

export function CardHeading({ title, description, href, action }: { title: string; description?: string; href?: string; action?: string }) {
  return <div className="card-heading"><div><h2>{title}</h2>{description && <p>{description}</p>}</div>
    {href && <Link className="text-link" to={href}>{action || "View all"} <ArrowRight size={15} /></Link>}</div>;
}

export function Feedback({ busy, error }: { busy?: boolean; error?: Error | null }) {
  if (busy) return <div className="status-box" role="status"><LoaderCircle size={19} className="spin" /> Loading…</div>;
  if (error) return <div className="status-box status-error" role="alert"><AlertCircle size={19} /><span>{error.message || "Something went wrong."}</span></div>;
  return null;
}

export function Empty({ children, action }: { children: ReactNode; action?: ReactNode }) {
  return <div className="empty-state"><Box size={30} strokeWidth={1.5} /><p>{children}</p>{action}</div>;
}

export function useOnline() {
  const [online, setOnline] = useState(navigator.onLine);
  useEffect(() => {
    const update = () => setOnline(navigator.onLine);
    window.addEventListener("online", update);
    window.addEventListener("offline", update);
    return () => {
      window.removeEventListener("online", update);
      window.removeEventListener("offline", update);
    };
  }, []);
  return online;
}

export function useInvalidate() {
  const client = useQueryClient();
  const { key } = useWorkspace();
  return () => client.invalidateQueries({ queryKey: key });
}

export function Submit({ children, busy, disabled, secondary, onClick }: {
  children: ReactNode; busy?: boolean; disabled?: boolean; secondary?: boolean;
  onClick?: (event: React.MouseEvent<HTMLButtonElement>) => void;
}) {
  const online = useOnline();
  return <button className={`button ${secondary ? "secondary" : "primary"}`} type={onClick ? "button" : "submit"} disabled={busy || disabled || !online} onClick={onClick}>
    {busy && <LoaderCircle size={16} className="spin" />}{children}
  </button>;
}

export function values(event: FormEvent<HTMLFormElement>) {
  event.preventDefault();
  return new FormData(event.currentTarget);
}

export function expiry(item: Pantry) {
  if (!item.expiresOn) return { label: "No expiry recorded", className: "quiet", days: Infinity };
  const days = daysUntil(item.expiresOn);
  if (days < 0) return { label: "Expired", className: "warning", days };
  if (days === 0) return { label: "Expires today", className: "warning", days };
  if (days <= 3) return { label: `${days} day${days === 1 ? "" : "s"} left`, className: "warning", days };
  return { label: `${days} days left`, className: "quiet", days };
}

const photos = ["chickpea", "paneer", "khichdi"];
export function MealPhoto({ meal, index }: { meal: Meal; index: number }) {
  const name = meal.name.toLowerCase();
  const photo = photos.find(candidate => name.includes(candidate)) || photos[index % photos.length];
  return <img src={`/images/${photo}.webp`} alt="" className="meal-photo" loading="lazy" />;
}

export function LineItems({ items }: { items: Item[] }) {
  return <ul className="line-items">{items.map(item => <li key={item.productId}>
    <div><strong>{item.name}</strong><small>{item.quantity} {item.quantity === 1 ? "pack" : "packs"} × {money(item.unitPricePaise)}</small></div>
    <strong>{money(item.totalPaise)}</strong>
  </li>)}</ul>;
}
