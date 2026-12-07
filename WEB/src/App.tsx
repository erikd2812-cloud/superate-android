import { useState } from "react";
import {
  Award, Bell, BookOpen, ChevronDown, CircleHelp, ClipboardList,
  Home, LogOut, Menu, Moon, Search, Settings, ShieldCheck,
  Sun, Users, X
} from "lucide-react";

type Section = "Inicio" | "Catálogo" | "Mis solicitudes" | "Mi progreso" | "Comunidad" | "Notificaciones" | "Mi cuenta";

const navigation: { label: Section; icon: typeof Home }[] = [
  { label: "Inicio", icon: Home },
  { label: "Catálogo", icon: BookOpen },
  { label: "Mis solicitudes", icon: ClipboardList },
  { label: "Mi progreso", icon: Award },
  { label: "Comunidad", icon: Users },
  { label: "Notificaciones", icon: Bell },
  { label: "Mi cuenta", icon: Settings }
];

export default function App() {
  const [section, setSection] = useState<Section>("Inicio");
  const [theme, setTheme] = useState<"light" | "dark">("light");
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const selectSection = (next: Section) => {
    setSection(next);
    setMobileMenuOpen(false);
  };

  return (
    <div className={`app-shell theme-${theme}`}>
      <aside className={`sidebar ${mobileMenuOpen ? "sidebar-open" : ""}`}>
        <div className="brand-lockup">
          <div className="brand-mark">S</div>
          <div>
            <div className="brand-name">Supérate</div>
            <div className="brand-tagline">El límite está en seguir creciendo</div>
          </div>
          <button className="icon-button mobile-close" aria-label="Cerrar menú" onClick={() => setMobileMenuOpen(false)}><X size={19} /></button>
        </div>

        <div className="workspace-label">MENÚ PRINCIPAL</div>
        <nav className="main-nav" aria-label="Navegación principal">
          {navigation.map(({ label, icon: Icon }) => (
            <button key={label} className={`nav-item ${section === label ? "active" : ""}`} onClick={() => selectSection(label)}>
              <Icon size={19} strokeWidth={1.8} />
              <span>{label}</span>
              {label === "Notificaciones" && <span className="nav-dot" />}
            </button>
          ))}
        </nav>

        <div className="sidebar-bottom">
          <button className="nav-item muted"><CircleHelp size={19} /><span>Ayuda y soporte</span></button>
          <div className="sidebar-divider" />
          <div className="account-mini">
            <div className="avatar">ED</div>
            <div className="account-copy"><strong>Cuenta</strong><span>Sesión no iniciada</span></div>
            <ChevronDown size={16} />
          </div>
        </div>
      </aside>

      {mobileMenuOpen && <button className="mobile-scrim" aria-label="Cerrar menú" onClick={() => setMobileMenuOpen(false)} />}

      <main className="main-area">
        <header className="topbar">
          <div className="topbar-left">
            <button className="icon-button mobile-menu" aria-label="Abrir menú" onClick={() => setMobileMenuOpen(true)}><Menu size={21} /></button>
            <div className="breadcrumb"><span>Supérate</span><span className="crumb-separator">/</span><strong>{section}</strong></div>
          </div>
          <div className="topbar-actions">
            <button className="icon-button search-button" aria-label="Buscar"><Search size={19} /></button>
            <button className="icon-button theme-toggle" aria-label="Cambiar tema" onClick={() => setTheme(theme === "light" ? "dark" : "light")}>
              {theme === "light" ? <Moon size={19} /> : <Sun size={19} />}
            </button>
            <div className="topbar-divider" />
            <button className="profile-trigger"><span className="avatar small">ED</span><span className="profile-name">Mi cuenta</span><ChevronDown size={15} /></button>
          </div>
        </header>

        <section className="page-content">
          {section === "Inicio" ? (
            <>
              <div className="welcome-row">
                <div>
                  <div className="eyebrow">TU ESPACIO DE CRECIMIENTO</div>
                  <h1>Bienvenido a <span>Supérate</span></h1>
                  <p className="page-subtitle">Tu camino de aprendizaje y acreditación comienza aquí.</p>
                </div>
                <div className="welcome-emblem"><Award size={31} strokeWidth={1.35} /></div>
              </div>
              <div className="hero-panel">
                <div className="hero-content">
                  <div className="hero-kicker"><ShieldCheck size={15} /> CRECIMIENTO CONTINUO</div>
                  <h2>El límite está en<br /><em>seguir creciendo.</em></h2>
                  <p>Explora especialidades, presenta solicitudes y lleva el seguimiento de tu progreso.</p>
                  <button className="primary-button" onClick={() => selectSection("Catálogo")}>Explorar catálogo <span>→</span></button>
                </div>
                <div className="hero-orbit orbit-one" />
                <div className="hero-orbit orbit-two" />
                <div className="hero-seal"><Award size={52} strokeWidth={1.1} /><span>SUPÉRATE</span></div>
              </div>
              <div className="section-heading"><div><h2>Tu espacio personal</h2><p>Accesos principales de la plataforma</p></div></div>
              <div className="quick-grid">
                <button className="quick-card" onClick={() => selectSection("Catálogo")}><span className="quick-icon red"><BookOpen size={20} /></span><strong>Catálogo</strong><span>Explora las especialidades disponibles</span><b>→</b></button>
                <button className="quick-card" onClick={() => selectSection("Mis solicitudes")}><span className="quick-icon gold"><ClipboardList size={20} /></span><strong>Mis solicitudes</strong><span>Consulta y gestiona tus solicitudes</span><b>→</b></button>
                <button className="quick-card" onClick={() => selectSection("Mi progreso")}><span className="quick-icon blue"><Award size={20} /></span><strong>Mi progreso</strong><span>Revisa tus especialidades acreditadas</span><b>→</b></button>
              </div>
            </>
          ) : (
            <div className="section-placeholder">
              <div className="placeholder-icon"><BookOpen size={25} /></div>
              <div className="eyebrow">SUPÉRATE</div>
              <h1>{section}</h1>
              <p>La estructura visual está preparada. La conexión de datos y las operaciones se incorporarán en la siguiente etapa de integración.</p>
              <button className="text-button" onClick={() => selectSection("Inicio")}>Volver al inicio <span>→</span></button>
            </div>
          )}
          <footer className="page-footer"><span>SUPÉRATE</span><span>Aprender · Crecer · Avanzar</span></footer>
        </section>
      </main>
    </div>
  );
}
