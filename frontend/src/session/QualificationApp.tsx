import { useEffect, useState, useSyncExternalStore } from 'react';
import type { FormEvent } from 'react';
import { createNativeIamCandidate } from '../api/nativeIam';
import { createSessionCoordinator, qualificationEnabled } from './coordinator';

const messages = {
  invalid:'Проверьте введённые значения.',
  unauthenticated:'Нет подтверждённой сессии. Выполните вход.',
  denied:'Доступ не подтверждён сервером. Обновите сессию.',
  'not-found':'Объект недоступен.',
  conflict:'Конфликт состояния. Обновите сессию.',
  'rate-limit':'Лимит запросов. Не повторяйте вход автоматически.',
  unavailable:'Сервер недоступен. Состояние не подтверждено.',
  'unknown-outcome':'Результат команды неизвестен. Проверьте сессию; не повторяйте команду автоматически.',
  'invalid-response':'Ответ сервера не соответствует контракту.'
};
export function QualificationApp() {
  const [session]=useState(()=>createSessionCoordinator(createNativeIamCandidate(new URL(window.location.href),window.fetch.bind(window))));
  const state=useSyncExternalStore(session.subscribe,session.getSnapshot);
  const [enabled,setEnabled]=useState(true);
  useEffect(()=>{
    const invalidate=()=>session.invalidate();
    const checkRoute=()=>{
      if(!qualificationEnabled(new URL(window.location.href),import.meta.env.VITE_RM_NATIVE_QUALIFICATION,import.meta.env.DEV)){
        invalidate();setEnabled(false);
      }
    };
    window.addEventListener('pagehide',invalidate);
    window.addEventListener('hashchange',checkRoute);
    return ()=>{window.removeEventListener('pagehide',invalidate);window.removeEventListener('hashchange',checkRoute);invalidate();};
  },[session]);
  function login(event:FormEvent<HTMLFormElement>){
    event.preventDefault();
    if(!enabled||session.getSnapshot().busy)return;
    const form=event.currentTarget;
    const data=new FormData(form);
    const email=String(data.get('email')??'');
    const password=String(data.get('password')??'');
    form.reset();
    void session.login(email,password);
  }
  function createEnterprise(event:FormEvent<HTMLFormElement>){
    event.preventDefault();
    if(!enabled||session.getSnapshot().busy||session.getSnapshot().creationPending)return;
    const form=event.currentTarget;
    const data=new FormData(form);
    const details={legalName:String(data.get('legalName')??''),displayName:String(data.get('displayName')??''),countryCode:String(data.get('countryCode')??''),additional:state.tenants.length>0};
    form.reset();
    void session.createEnterprise(details);
  }
  const known=state.phase==='ready'||state.phase==='selected';
  if(!enabled)return <main><h1>Контекст очищен</h1><p>Для перехода в другой режим перезагрузите страницу. Если выход не был выполнен, серверная сессия может сохраняться.</p></main>;
  return <main className="iam-qualification" data-testid="iam-qualification">
    <header><p className="eyebrow">RM / P0-0 / HTTPS QUALIFICATION</p><h1>Вход и предприятие</h1><p className="notice">Только локальный квалификационный контур. Реальные запросы IAM; CRM, Tasks и другие бизнес-действия не открыты.</p></header>
    <section className="rm-panel" aria-label="Состояние сессии">
      <p role="status" data-testid="session-phase">{state.phase}</p>
      {state.failure&&<p role="alert">{messages[state.failure]}</p>}
      <div className="rm-actions"><button disabled={state.busy} onClick={()=>void session.refresh()}>Проверить сессию</button><button disabled={state.busy} onClick={()=>void session.logout()}>Выйти</button></div>
    </section>
    {!known&&<form className="rm-panel" onSubmit={login} aria-label="Вход">
      <h2>Вход в RM</h2>
      <label className="rm-field">Email<input name="email" type="email" autoComplete="username" required maxLength={320} disabled={state.busy}/></label>
      <label className="rm-field">Пароль<input name="password" type="password" autoComplete="current-password" required maxLength={256} disabled={state.busy}/></label>
      <button type="submit" disabled={state.busy}>Войти</button>
    </form>}
    {known&&<section className="rm-panel" aria-label="Доступные предприятия">
      <h2>Доступные предприятия</h2><p>Список получен от backend. Членство не означает допуск всех бизнес-операций.</p>
      {!state.tenants.length&&<p>Нет доступных предприятий. Можно запросить создание первого предприятия.</p>}
      <div className="iam-tenants">{state.tenants.map(t=><button key={t.tenantId} type="button" data-testid="tenant-choice" disabled={state.busy||state.creationPending} aria-pressed={state.selected?.tenantId===t.tenantId} onClick={()=>void session.select(t.tenantId)}><strong>{t.displayName}</strong><small>{t.membershipRole}</small></button>)}</div>
      {state.selected&&<div className="rm-panel" data-testid="selected-tenant"><h3>Выбранное предприятие</h3><strong>{state.selected.displayName}</strong><p>Контекст подтверждён последним ответом сервера. Не является разрешением для последующих запросов.</p></div>}
    </section>}
    {state.creationPending&&<section className="rm-panel" role="alert" data-testid="enterprise-pending"><h2>Результат создания требует проверки</h2><p>Проверьте сессию и список предприятий. Отсутствие предприятия в списке не доказывает отмену операции. Повторное создание и выбор заблокированы в текущем контуре; не создавайте новый запрос после выхода или перезагрузки, пока результат не выяснен.</p></section>}
    {known&&!state.creationPending&&<form className="rm-panel" aria-label="Создание предприятия" onSubmit={createEnterprise}>
      <h2>{state.tenants.length?'Создать дополнительное предприятие':'Создать первое предприятие'}</h2>
      <p>Сервер проверяет подтверждение email и допустимость создания. Создание не выбирает предприятие автоматически.</p>
      <label className="rm-field">Юридическое название<input name="legalName" required maxLength={300} disabled={state.busy}/></label>
      <label className="rm-field">Отображаемое название<input name="displayName" required maxLength={200} disabled={state.busy}/></label>
      <label className="rm-field">Код страны (ISO alpha-2)<input name="countryCode" defaultValue="KZ" required pattern="[A-Za-z]{2}" maxLength={2} disabled={state.busy}/></label>
      <button type="submit" disabled={state.busy}>Создать предприятие</button>
    </form>}
    <footer>IAM-P01 / IAM-P05 · R3 candidate · RU · production HOLD</footer>
  </main>;
}
