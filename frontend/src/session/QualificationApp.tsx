import { useEffect, useState, useSyncExternalStore } from 'react';
import type { FormEvent } from 'react';
import { createNativeIamCandidate, grantablePermissions } from '../api/nativeIam';
import { BusinessPanel } from './BusinessPanel';
import type { IdentityAction } from './coordinator';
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
  function identity(action:IdentityAction,event:FormEvent<HTMLFormElement>){
    event.preventDefault();
    const snapshot=session.getSnapshot();
    if(!enabled||snapshot.busy||snapshot.phase!=='anonymous'||snapshot.creationPending)return;
    const form=event.currentTarget;
    const data=new FormData(form);
    const emailAction=action==='register'||action==='requestPasswordReset';
    const value=emailAction?String(data.get('email')??''):{challengeId:String(data.get('challengeId')??'').trim(),proof:String(data.get('proof')??''),password:String(data.get('password')??'')};
    if(!emailAction&&typeof value!=='string'&&value.password!==String(data.get('repeatPassword')??'')){
      const field=form.elements.namedItem('repeatPassword') as HTMLInputElement;
      field.setCustomValidity('Пароли не совпадают.');field.reportValidity();return;
    }
    form.reset();
    void session.identity(action,value);
  }
  function inviteMember(event:FormEvent<HTMLFormElement>){
    event.preventDefault();
    if(!enabled||session.getSnapshot().busy)return;
    const form=event.currentTarget;
    const userId=String(new FormData(form).get('userId')??'').trim();
    form.reset();
    void session.inviteMember(userId);
  }
  useEffect(()=>{
    if(!state.share)return;
    const remaining=Date.parse(state.share.expiresAt)-Date.now();
    const timer=window.setTimeout(()=>session.hideShareCode(),Math.max(0,remaining));
    return ()=>window.clearTimeout(timer);
  },[session,state.share]);
  const known=state.phase==='ready'||state.phase==='selected';
  const sections=[
    {id:'rm-session',label:'Сессия',visible:true},
    {id:'rm-identity',label:'Регистрация и восстановление',visible:state.phase==='anonymous'&&!state.creationPending},
    {id:'rm-enterprises',label:'Предприятия',visible:known},
    {id:'rm-invitations',label:'Приглашения',visible:known&&!state.creationPending},
    {id:'rm-members',label:'Сотрудники',visible:!!state.selected&&!state.creationPending},
    {id:'rm-access',label:'Роли и полномочия',visible:!!state.selected&&!state.creationPending},
    {id:'rm-warehouse-scopes',label:'Складские назначения',visible:!!state.selected&&!state.creationPending},
    {id:'rm-business-workspace',label:'Рабочие модули',visible:!!state.selected&&!state.busy&&!state.creationPending},
    {id:'rm-enterprise-create',label:'Создание предприятия',visible:known&&!state.creationPending}
  ];
  function jumpTo(id:string){
    const target=document.getElementById(id);
    if(target){target.focus({preventScroll:true});target.scrollIntoView({block:'start',behavior:'auto'});}
  }
  if(!enabled)return <main><h1>Контекст очищен</h1><p>Для перехода в другой режим перезагрузите страницу. Если выход не был выполнен, серверная сессия может сохраняться.</p></main>;
  return <main className="iam-qualification rm-enterprise" data-testid="iam-qualification">
    <header><p className="eyebrow">RM / ENTERPRISE WORKSPACE / HTTPS QUALIFICATION</p><h1>Рабочее пространство предприятия</h1><p className="notice">Только локальный квалификационный контур. Реальные запросы IAM, CRM, Tasks, Catalog, Storefront, Inventory, Sales и Returns. Production release закрыт.</p></header>
    <div className="rm-shell">
    <aside className="rm-shell-navigation" aria-label="Навигация IAM и предприятия">
      <p className="eyebrow">RM · WORKSPACE</p>
      <strong>{state.selected?.displayName??'Выберите предприятие'}</strong>
      <p className="rm-muted">{state.selected?.membershipRole??(known?'Сессия подтверждена':'Сессия не подтверждена')}</p>
      <nav aria-label="Разделы приложения">{sections.filter(s=>s.visible).map(s=><button key={s.id} type="button" disabled={state.busy} aria-controls={s.id} onClick={()=>jumpTo(s.id)}>Перейти: {s.label}</button>)}</nav>
      <p className="rm-muted">Навигация не предоставляет прав. Доступ проверяется backend.</p>
    </aside>
    <div className="rm-shell-content">
    <section id="rm-session" tabIndex={-1} className="rm-panel" aria-label="Состояние сессии">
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
    {state.phase==='anonymous'&&!state.creationPending&&<section id="rm-identity" tabIndex={-1} className="rm-panel" aria-label="Регистрация и восстановление">
      <h2>Регистрация и восстановление доступа</h2>
      {state.identityResult&&<p role="status" data-testid="identity-result">{state.identityResult==='request-accepted'?'Запрос принят. Если он допустим, инструкции будут направлены на указанный адрес.':state.identityResult==='registration-confirmed'?'Регистрация подтверждена. Выполните вход отдельно.':'Пароль изменён. Выполните вход отдельно с новым паролем.'}</p>}
      <p>Используйте challenge ID и proof из квалификационного канала доставки. Не вставляйте секреты в URL. Повторная отправка не выполняется автоматически.</p>
      {([{action:'register',title:'Регистрация',button:'Запросить регистрацию',id:'IAM-P02'},{action:'requestPasswordReset',title:'Запрос восстановления пароля',button:'Запросить восстановление',id:'IAM-P04'}] as const).map(item=><form key={item.action} className="rm-panel" aria-label={item.title} data-view-id={item.id} onSubmit={event=>identity(item.action,event)}>
        <h3>{item.title}</h3>
        <label className="rm-field">Email<input type="email" name="email" required maxLength={320} autoComplete="email" disabled={state.busy}/></label>
        <button type="submit" disabled={state.busy}>{item.button}</button>
      </form>)}
      {([{action:'verifyRegistration',title:'Подтверждение email',button:'Подтвердить регистрацию',id:'IAM-P03'},{action:'confirmPasswordReset',title:'Подтверждение восстановления',button:'Установить новый пароль',id:'IAM-P04'}] as const).map(item=><form key={item.action} className="rm-panel" aria-label={item.title} data-view-id={item.id} onSubmit={event=>identity(item.action,event)}>
        <h3>{item.title}</h3>
        <label className="rm-field">Challenge ID<input name="challengeId" required maxLength={36} pattern="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}" autoComplete="off" disabled={state.busy}/></label>
        <label className="rm-field">Proof<input name="proof" type="password" required minLength={32} maxLength={256} autoComplete="off" disabled={state.busy}/></label>
        <label className="rm-field">Новый пароль<input name="password" type="password" required minLength={15} maxLength={256} autoComplete="new-password" disabled={state.busy}/></label>
        <label className="rm-field">Повторите пароль<input name="repeatPassword" type="password" required minLength={15} maxLength={256} autoComplete="new-password" disabled={state.busy} onInput={event=>event.currentTarget.setCustomValidity('')}/></label>
        <button type="submit" disabled={state.busy}>{item.button}</button>
      </form>)}
    </section>}
    {known&&<section id="rm-enterprises" tabIndex={-1} className="rm-panel" aria-label="Доступные предприятия">
      <h2>Доступные предприятия</h2><p>Список получен от backend. Членство не означает допуск всех бизнес-операций.</p>
      {!state.tenants.length&&<p>Нет доступных предприятий. Можно запросить создание первого предприятия.</p>}
      <div className="iam-tenants">{state.tenants.map(t=><button key={t.tenantId} type="button" data-testid="tenant-choice" disabled={state.busy||state.creationPending} aria-pressed={state.selected?.tenantId===t.tenantId} onClick={()=>void session.select(t.tenantId)}><strong>{t.displayName}</strong><small>{t.membershipRole}</small></button>)}</div>
      {state.selected&&<div className="rm-panel" data-testid="selected-tenant"><h3>Выбранное предприятие</h3><strong>{state.selected.displayName}</strong><p>Контекст подтверждён последним ответом сервера. Не является разрешением для последующих запросов.</p></div>}
    </section>}
    {known&&!state.creationPending&&<section id="rm-invitations" tabIndex={-1} className="rm-panel" data-view-id="IAM-P11" aria-label="Входящие приглашения">
      <h2>Входящие приглашения</h2>
      <form aria-label="Код для приглашения" onSubmit={e=>{e.preventDefault();const f=e.currentTarget;const d=new FormData(f);void session.issueShareCode(String(d.get('tenantId')??'').trim());f.reset();}}>
        <label className="rm-field">UUID предприятия от владельца<input name="tenantId" required maxLength={36} pattern="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}" autoComplete="off"/></label>
        <button type="submit">Выпустить код для приглашения</button>
      </form>
      <button onClick={()=>void session.revokeShareCode()}>Отозвать мой код</button>
      {state.share&&<div className="rm-panel"><p>Код для предприятия {state.share.tenantId}. Передайте лично владельцу. Не вставляйте в URL.</p><label className="rm-field">Одноразовый код<input readOnly value={state.share.token} autoComplete="off"/></label><p>Действует до {state.share.expiresAt}</p><button onClick={()=>session.hideShareCode()}>Скрыть код (без отзыва)</button></div>}
      {state.admin.result==='code-revoked'&&<p role="status">Сервер подтвердил отзыв кода.</p>}
      <button disabled={state.busy} onClick={()=>void session.loadInvitations()}>Загрузить приглашения</button>
      {state.admin.result==='invitation-accepted'&&<p role="status">Приглашение принято; членство подтверждено списком предприятий. Выберите предприятие отдельно.</p>}
      {state.admin.inbox&&state.admin.inbox.length===0&&<p>Нет ожидающих приглашений.</p>}
      {state.admin.inbox?.map(i=><div className="rm-panel" key={i.invitationId}><p>Предприятие: {i.tenantId}</p><p>Действует до: {i.expiresAt}</p><button disabled={state.busy} onClick={()=>void session.acceptInvitation(i.invitationId)}>Принять приглашение</button></div>)}
    </section>}
    {state.selected&&!state.creationPending&&<section id="rm-members" tabIndex={-1} className="rm-panel" aria-label="Администрирование предприятия">
      <h2>Сотрудники: {state.selected.displayName}</h2>
      <p>UUID предприятия для передачи сотруднику: {state.selected.tenantId}</p>
      <form aria-label="Приглашение по коду сотрудника" onSubmit={e=>{e.preventDefault();const f=e.currentTarget;const d=new FormData(f);void session.redeemShareCode(String(d.get('token')??'').trim());f.reset();}}>
        <label className="rm-field">Код сотрудника<input name="token" type="password" required minLength={43} maxLength={43} pattern="[A-Za-z0-9_-]{43}" autoComplete="off"/></label>
        <button type="submit">Использовать код</button>
      </form>
      {state.admin.result==='code-redeemed'&&<p role="status">Приглашение создано. Сотрудник должен принять его отдельно.</p>}
      <p>Доступ к операциям проверяет сервер. UUID сотрудника предоставляется из доверенного квалификационного источника; глобальный поиск не подключён.</p>
      <form data-view-id="ORG-P08" aria-label="Приглашение сотрудника" onSubmit={inviteMember}>
        <label className="rm-field">UUID сотрудника<input name="userId" required maxLength={36} pattern="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}" disabled={state.busy}/></label>
        <button type="submit" disabled={state.busy}>Создать приглашение</button>
      </form>
      {state.admin.result==='invitation-issued'&&<p role="status">Сервер подтвердил создание приглашения.</p>}
      <section data-view-id="ORG-P06" aria-label="Реестр сотрудников">
        <button disabled={state.busy} onClick={()=>void session.loadMembers(0)}>Обновить реестр сотрудников</button>
        {state.admin.members&&<><p>Всего: {state.admin.members.totalElements}</p>
          {state.admin.members.items.length===0&&<p>Нет сотрудников на этой странице.</p>}
          <ul>{state.admin.members.items.map(m=><li key={m.userId}><strong>{m.userId}</strong> · {m.membershipRole} · {m.status}</li>)}</ul>
          <button disabled={state.busy||state.admin.members.page===0} onClick={()=>void session.loadMembers((state.admin.members?.page??0)-1)}>Предыдущая</button>
          <button disabled={state.busy||state.admin.members.page+1>=state.admin.members.totalPages} onClick={()=>void session.loadMembers((state.admin.members?.page??0)+1)}>Следующая</button>
        </>}
      </section>
    </section>}
    {state.selected&&!state.creationPending&&<section id="rm-access" tabIndex={-1} className="rm-panel" aria-label="Роли и эффективный доступ">
      <h2>Роли и полномочия</h2>
      <button disabled={state.busy} onClick={()=>void session.loadRbac()}>Загрузить полномочия</button>
      {state.rbac?.my&&<section data-view-id="ORG-P12" aria-label="Мой эффективный доступ">
        <h3>Мой эффективный доступ</h3><p>{state.rbac.my.membershipRole} · RBAC: {state.rbac.my.rbacEnforced?'включён':'выключен'}</p>
        <p>Роли: {state.rbac.my.functionalRoles.join(', ')||'нет'}</p>
        <p>Полномочия: {state.rbac.my.permissions.join(', ')||'нет'}</p><p>Снимок сервера не заменяет проверку конкретной операции и складской области.</p>
      </section>}
      {state.rbac?.my?.permissions.includes('TENANT_RBAC_MANAGE')&&<>
        {state.rbac.result&&<p role="status">Изменение подтверждено повторным чтением.</p>}
        <section data-view-id="ORG-P10" aria-label="Функциональные роли">
          <h3>Функциональные роли</h3>
          <form onSubmit={e=>{e.preventDefault();const f=e.currentTarget;const d=new FormData(f);void session.changeRole({kind:'create',code:String(d.get('code')??''),displayName:String(d.get('displayName')??'')});f.reset();}}>
            <label className="rm-field">Код роли<input name="code" required pattern="[A-Z][A-Z0-9_]{2,63}" maxLength={64}/></label>
            <label className="rm-field">Название роли<input name="displayName" required maxLength={120}/></label><button type="submit">Создать роль</button>
          </form>
          {state.rbac.roles.map(r=><div key={r.id} className="rm-panel"><strong>{r.displayName} · {r.code}</strong><p>{r.active?'Активна':'Неактивна'}</p>
            <button onClick={()=>void session.loadRbac(r.id,null,state.rbac?.members?.page??0)}>Открыть полномочия</button>
            <button onClick={()=>void session.changeRole({kind:'active',roleId:r.id,active:!r.active})}>{r.active?'Деактивировать':'Активировать'}</button>
            {r.active&&<><button onClick={()=>void session.changeRole({kind:'own',roleId:r.id,grant:true})}>Назначить себе рабочую роль</button><button onClick={()=>void session.changeRole({kind:'own',roleId:r.id,grant:false})}>Снять свою рабочую роль</button></>}
          </div>)}
        </section>
        {state.rbac.roleId&&<section data-view-id="ORG-P11" aria-label="Матрица полномочий">
          <h3>Матрица полномочий</h3><p>{state.rbac.roles.find(r=>r.id===state.rbac?.roleId)?.displayName}</p>
          {grantablePermissions.map(p=><label key={p} className="rm-field"><span><input type="checkbox" checked={state.rbac?.grants.includes(p)??false} disabled={!state.rbac?.roles.find(r=>r.id===state.rbac?.roleId)?.active&&!state.rbac?.grants.includes(p)} onChange={e=>{const roleId=state.rbac?.roleId;if(roleId)void session.changeRole({kind:'permission',roleId,permission:p,grant:e.currentTarget.checked});}}/> {p}</span></label>)}
          <p>Служебные и неделегируемые полномочия не предлагаются к назначению.</p>
        </section>}
        <section aria-label="Назначение ролей сотрудникам"><h3>Назначения сотрудникам</h3>
          {state.rbac.members?.items.map(m=><div className="rm-panel" key={m.userId}><strong>{m.userId}</strong><p>{m.status}</p>
            <button onClick={()=>void session.loadRbac(state.rbac?.roleId??null,m.userId,state.rbac?.members?.page??0)}>Эффективный доступ сотрудника</button>
            {state.rbac?.roles.map(r=>{const assigned=state.rbac?.assignments.some(a=>a.userId===m.userId&&a.roleId===r.id)??false;return <label key={r.id} className="rm-field"><span><input type="checkbox" checked={assigned} disabled={m.membershipRole==='OWNER'||(!assigned&&(!r.active||m.status!=='ACTIVE'))} onChange={e=>void session.changeRole({kind:'assignment',roleId:r.id,userId:m.userId,grant:e.currentTarget.checked})}/> {r.displayName}</span></label>})}
          </div>)}
          {state.rbac.members&&<><button disabled={state.rbac.members.page===0} onClick={()=>void session.loadRbac(null,null,(state.rbac?.members?.page??0)-1)}>Предыдущая страница</button><button disabled={state.rbac.members.page+1>=state.rbac.members.totalPages} onClick={()=>void session.loadRbac(null,null,(state.rbac?.members?.page??0)+1)}>Следующая страница</button></>}
          {state.rbac.employee&&<section aria-label="Эффективный доступ сотрудника"><h4>{state.rbac.employee.userId}</h4><p>{state.rbac.employee.membershipStatus} · {state.rbac.employee.eligible?'допущен к проекции':'не допущен'}</p><p>Роли: {state.rbac.employee.effective?.functionalRoles.join(', ')||'нет'}</p><p>Полномочия: {state.rbac.employee.effective?.permissions.join(', ')||'нет'}</p></section>}
        </section>
      </>}
    </section>}
    {state.selected&&!state.creationPending&&<section id="rm-warehouse-scopes" tabIndex={-1} className="rm-panel" aria-label="Складские назначения" data-view-id="ORG-P14">
      <h2>Складская область ответственности</h2>
      <p>Для списка складов требуется ORGANIZATION_LOCATION_READ, для управления назначениями — TENANT_RBAC_MANAGE. При необходимости владелец назначает себе рабочую роль. Scope не заменяет операционные полномочия.</p>
      <button onClick={()=>void session.loadWarehouse()}>Загрузить склады и сотрудников</button>
      {state.warehouse&&<>
        {state.warehouse.confirmed&&<p role="status">Складское назначение подтверждено серверным чтением.</p>}
        <h3 data-view-id="ORG-P05">Склады</h3>
        {state.warehouse.locations.items.map(w=><button key={w.id} aria-pressed={state.warehouse?.warehouseId===w.id} onClick={()=>void session.loadWarehouse(state.warehouse?.locations.page??0,state.warehouse?.members.page??0,w.id,state.warehouse?.userId??null)}>{w.name} · {w.status}</button>)}
        <button disabled={state.warehouse.locations.page===0} onClick={()=>void session.loadWarehouse((state.warehouse?.locations.page??0)-1,state.warehouse?.members.page??0)}>Предыдущие склады</button>
        <button disabled={state.warehouse.locations.page+1>=state.warehouse.locations.totalPages} onClick={()=>void session.loadWarehouse((state.warehouse?.locations.page??0)+1,state.warehouse?.members.page??0)}>Следующие склады</button>
        <h3>Сотрудники</h3>
        {state.warehouse.members.items.map(m=><button key={m.userId} aria-pressed={state.warehouse?.userId===m.userId} onClick={()=>void session.loadWarehouse(state.warehouse?.locations.page??0,state.warehouse?.members.page??0,state.warehouse?.warehouseId??null,m.userId)}>{m.userId} · {m.status}</button>)}
        <button disabled={state.warehouse.members.page===0} onClick={()=>void session.loadWarehouse(state.warehouse?.locations.page??0,(state.warehouse?.members.page??0)-1)}>Предыдущие сотрудники</button>
        <button disabled={state.warehouse.members.page+1>=state.warehouse.members.totalPages} onClick={()=>void session.loadWarehouse(state.warehouse?.locations.page??0,(state.warehouse?.members.page??0)+1)}>Следующие сотрудники</button>
        {state.warehouse.staff&&<section><h3>Назначения по складу</h3><ul>{state.warehouse.staff.items.map(s=><li key={s.userId}>{s.userId} · {s.state} · v{s.rowVersion}</li>)}</ul><button disabled={state.warehouse.staff.page===0} onClick={()=>{const w=state.warehouse;if(w)void session.loadWarehouse(w.locations.page,w.members.page,w.warehouseId,w.userId,(w.staff?.page??0)-1,w.scopes?.page??0)}}>Предыдущие назначения</button><button disabled={state.warehouse.staff.page+1>=state.warehouse.staff.totalPages} onClick={()=>{const w=state.warehouse;if(w)void session.loadWarehouse(w.locations.page,w.members.page,w.warehouseId,w.userId,(w.staff?.page??0)+1,w.scopes?.page??0)}}>Следующие назначения</button></section>}
        {state.warehouse.scopes&&<section><h3>Складские области сотрудника</h3><ul>{state.warehouse.scopes.items.map(s=><li key={s.warehouseId}>{s.warehouseId} · {s.state} · {s.warehouseStatus} · v{s.rowVersion}</li>)}</ul><button disabled={state.warehouse.scopes.page===0} onClick={()=>{const w=state.warehouse;if(w)void session.loadWarehouse(w.locations.page,w.members.page,w.warehouseId,w.userId,w.staff?.page??0,(w.scopes?.page??0)-1)}}>Предыдущие области</button><button disabled={state.warehouse.scopes.page+1>=state.warehouse.scopes.totalPages} onClick={()=>{const w=state.warehouse;if(w)void session.loadWarehouse(w.locations.page,w.members.page,w.warehouseId,w.userId,w.staff?.page??0,(w.scopes?.page??0)+1)}}>Следующие области</button></section>}
        {state.warehouse.warehouseId&&state.warehouse.userId&&<div className="rm-actions"><button disabled={!state.warehouse.locations.items.some(w=>w.id===state.warehouse?.warehouseId&&w.status==='ACTIVE')||!state.warehouse.members.items.some(m=>m.userId===state.warehouse?.userId&&m.status==='ACTIVE')} onClick={()=>void session.changeWarehouse(true)}>Назначить склад</button><button onClick={()=>void session.changeWarehouse(false)}>Отозвать назначение</button></div>}
      </>}
    </section>}
    {state.selected&&!state.busy&&!state.creationPending&&<div id="rm-business-workspace" tabIndex={-1}><BusinessPanel session={session} state={state}/></div>}
    {state.creationPending&&<section className="rm-panel" role="alert" data-testid="enterprise-pending"><h2>Результат создания требует проверки</h2><p>Проверьте сессию и список предприятий. Отсутствие предприятия в списке не доказывает отмену операции. Повторное создание и выбор заблокированы в текущем контуре; не создавайте новый запрос после выхода или перезагрузки, пока результат не выяснен.</p></section>}
    {known&&!state.creationPending&&<form id="rm-enterprise-create" tabIndex={-1} className="rm-panel" aria-label="Создание предприятия" data-view-id="IAM-P06" onSubmit={createEnterprise}>
      <h2>{state.tenants.length?'Создать дополнительное предприятие':'Создать первое предприятие'}</h2>
      <p>Сервер проверяет подтверждение email и допустимость создания. Создание не выбирает предприятие автоматически.</p>
      <label className="rm-field">Юридическое название<input name="legalName" required maxLength={300} disabled={state.busy}/></label>
      <label className="rm-field">Отображаемое название<input name="displayName" required maxLength={200} disabled={state.busy}/></label>
      <label className="rm-field">Код страны (ISO alpha-2)<input name="countryCode" defaultValue="KZ" required pattern="[A-Za-z]{2}" maxLength={2} disabled={state.busy}/></label>
      <button type="submit" disabled={state.busy}>Создать предприятие</button>
    </form>}
    </div></div>
    <footer>IAM / ORG · R11.5 candidate · RU · production HOLD</footer>
  </main>;
}
