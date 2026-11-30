import type { ReactNode } from "react";

import { Header } from "./Header";
import { Footer } from "./Footer";
import { Navigation } from "./Navigation";

interface AppShellProps {
  children: ReactNode;
}

export function AppShell({ children }: AppShellProps) {
  return (
    <div className="app-shell">
      <Header />

      <Navigation />

      <main id="main-content" className="app-main">
        <div className="page-container">{children}</div>
      </main>

      <Footer />
    </div>
  );
}
