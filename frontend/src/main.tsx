import { StrictMode, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import registry from './design-preview.json';
import { healthIsUp, healthPath, visiblePages, parsePreviewRoute } from './model';
import { PreviewPage, implementedPages } from './pages/PreviewPage';
import {PublicOffer,publicPreviewRef} from './PublicOffer';
import {BuyerWorkspace,buyerRoute} from './BuyerWorkspace';
import { QualificationApp } from './session/QualificationApp';
import { qualificationEnabled } from './session/coordinator';
import './style.css';

type Health = 'checking' | 'up' | 'down';
function App() {
  const [workspace, setWorkspace] = useState('WP-01');
  const [query, setQuery] = useState('');
  const [selected, setSelected] = useState<string | null>(null);
  const [health, setHealth] = useState<Health>('checking');
  const [retry, setRetry] = useState(0);
  const pages = visiblePages(registry.pages, workspace, query);
  const current = pages.find(p => p.id === selected);
  const allowed = new Set(registry.pages.filter(p => p.workplaces.includes(workspace)).map(p => p.id));
  function navigate(w: string, id: string | null) {
    const target = '#'+w+(id?'/'+id:'');
    if(window.location.hash!==target) window.location.hash=target;
    else {setWorkspace(w);setSelected(id);setQuery('');}
  }
  useEffect(()=>{
    const sync=()=>{
      const route=parsePreviewRoute(window.location.hash,registry.pages,registry.workspaces.map(w=>w.id));
      setWorkspace(route.workspace);setSelected(route.page);setQuery('');
    };
    sync();window.addEventListener('hashchange',sync);
    return ()=>window.removeEventListener('hashchange',sync);
  },[]);
  useEffect(() => {
    const controller = new AbortController();
    setHealth('checking');
    const run = async () => {
      try {
        const response = await fetch(healthPath(new URL(window.location.href), import.meta.env.DEV), {
          credentials: 'omit', cache: 'no-store', redirect: 'error', signal: controller.signal
        });
        const up = response.ok && healthIsUp(await response.json());
        if (!controller.signal.aborted) setHealth(up ? 'up' : 'down');
      } catch {
        if (!controller.signal.aborted) setHealth('down');
      }
    };
    void run();
    return () => controller.abort();
  }, [retry]);
  return <div className="app">
    <header className="top"><div className="brand"><span className="logo">RM</span><div><strong>Retail Management</strong><small>Инженерный контур</small></div></div>
      <div className="health"><span role="status" data-testid="health" className={health}>{
        health === 'up' ? 'API: UP' : health === 'down' ? 'API: недоступен' : 'API: проверка'
      }</span><button onClick={() => setRetry(n => n + 1)}>Обновить</button></div>
    </header>
    <aside className="sidebar"><p className="eyebrow">РАБОЧИЕ МЕСТА · PREVIEW</p><nav aria-label="Рабочие места">
      {registry.workspaces.map(w => <button key={w.id} aria-pressed={workspace === w.id} onClick={() => navigate(w.id,null)}>{w.id} · {w.label}</button>)}
    </nav></aside>
    <main><div className="notice" role="note"><strong>Smoke / Design Preview</strong> — демонстрационные страницы и каталог проектов, не назначение ролей и не доступ к данным. Все бизнес-команды отключены.</div>
      <div className="heading"><div><p className="eyebrow">RM / {workspace}</p><h1>{registry.workspaces.find(w => w.id === workspace)?.label}</h1><p>Экраны из канонического дизайн-реестра.</p></div><div className="metric"><strong>{pages.length}</strong><small>кандидатов в этом представлении</small></div></div>
      <label className="search">Поиск экранов<input value={query} onChange={e => {setQuery(e.target.value); setSelected(null);}} placeholder="Название, ID или модуль" /></label>
      <div className="content">
        <section aria-label="Экраны" className="page-list">{pages.length === 0 && <p>Нет совпадений.</p>}
          {pages.map(p => <button className="page" key={p.id} aria-pressed={selected === p.id} onClick={() => navigate(workspace,p.id)}><small>{p.module} · {p.id}</small><strong>{p.title}</strong><span>{implementedPages.has(p.id)?'REACT PREVIEW':'DESIGN HOLD'}</span></button>)}
        </section>
        <section className="detail" aria-label="Проект экрана">{current ? <><small>{current.id}</small><h2>{current.title}</h2><p>Модуль {current.module}. Живая интеграция требует отдельной квалификации.</p><PreviewPage key={current.id} pageId={current.id} allowed={allowed} onNavigate={id=>navigate(workspace,id)}/><button disabled>Бизнес-действие заблокировано</button></> : <><h2>Выберите экран</h2><p>Откройте страницу для просмотра React preview или проектной карточки. Персональные и tenant-данные не загружаются.</p></>}</section>
      </div>
    </main>
    <footer>RM · 223 дизайн-кандидата · 13 рабочих мест · NON-LIVE FOUNDATION</footer>
  </div>;
}
const root = document.getElementById('root');
if (!root) throw new Error('Root element missing');
const qualify=qualificationEnabled(new URL(window.location.href),import.meta.env.VITE_RM_NATIVE_QUALIFICATION,import.meta.env.DEV);
const publicRef=publicPreviewRef(new URL(window.location.href),import.meta.env.VITE_RM_NATIVE_QUALIFICATION,import.meta.env.DEV);
const buyer=buyerRoute(new URL(window.location.href),import.meta.env.VITE_RM_NATIVE_QUALIFICATION,import.meta.env.DEV);
createRoot(root).render(<StrictMode>{buyer!==null?<BuyerWorkspace reference={buyer.reference}/>:publicRef?<PublicOffer reference={publicRef}/>:qualify?<QualificationApp/>:<App/>}</StrictMode>);
