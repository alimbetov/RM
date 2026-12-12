import type {FormEvent} from 'react';
import {taskTitles,taskStates,taskTransitions,interactionKinds} from '../api/nativeIam';
import type {CustomerFilter,TaskTitle,TaskState,TaskMove} from '../api/nativeIam';
import type {createSessionCoordinator,SessionSnapshot} from './coordinator';

const titleLabels:Record<TaskTitle,string>={'Prepare customer call':'Подготовить звонок клиенту','Review order':'Проверить заказ','Check inventory':'Проверить остатки','Review document':'Проверить документ','General operations':'Общие операции'};
const moveLabels:Record<TaskMove,string>={start:'Начать',block:'Заблокировать',resume:'Возобновить',complete:'Завершить'};
export function BusinessPanel({session,state}:{session:ReturnType<typeof createSessionCoordinator>;state:SessionSnapshot}){
  const view=state.business;
  if(!state.selected||state.busy||state.creationPending)return null;
  const hold=state.businessWriteHold;
  function filterCrm(e:FormEvent<HTMLFormElement>){
    e.preventDefault();const d=new FormData(e.currentTarget);const filter:CustomerFilter={};
    const type=d.get('type'),status=d.get('status'),name=String(d.get('name')??'').trim();
    if(type==='COMPANY'||type==='PERSON')filter.type=type;if(status==='ACTIVE'||status==='ARCHIVED')filter.status=status;if(name)filter.companyNameContains=name;
    void session.loadCrm(0,filter);
  }
  function save(e:FormEvent<HTMLFormElement>,edit=false,person=false){e.preventDefault();const name=String(new FormData(e.currentTarget).get('name')??'');if(person)void session.savePerson(name,edit);else void session.saveCompany(name,edit);}
  return <section className="rm-panel" aria-label="Рабочие модули CRM и Tasks">
    <h2>Рабочие модули</h2><p>Закрытая HTTPS-квалификация. Реальные данные выбранного предприятия, доступ определяет сервер.</p>
    <div className="rm-actions"><button onClick={()=>void session.loadCrm()}>CRM — Клиенты</button><button onClick={()=>void session.loadTasks()}>Tasks — Мои задачи</button></div>
    {hold&&<p role="alert">Неизвестный исход предыдущей бизнес-команды. Запись заблокирована до ручной сверки результата. Перезагрузка не доказывает отмену операции.</p>}
    {view?.kind==='crm'&&<section data-view-id="CRM-P01" aria-label="Реестр клиентов">
      <h3>Клиенты</h3>
      {view.confirmed&&<p role="status">Компания подтверждена повторным чтением.</p>}
      <form aria-label="Фильтры клиентов" onSubmit={filterCrm}>
        <label className="rm-field">Тип<select name="type" defaultValue={view.filter.type??''}><option value="">Все</option><option value="COMPANY">Юрлицо</option><option value="PERSON">Физлицо</option></select></label>
        <label className="rm-field">Статус<select name="status" defaultValue={view.filter.status??''}><option value="">Все</option><option value="ACTIVE">ACTIVE</option><option value="ARCHIVED">ARCHIVED</option></select></label>
        <label className="rm-field">Название компании<input name="name" maxLength={100} defaultValue={view.filter.companyNameContains??''}/></label><button type="submit">Найти клиентов</button>
      </form>
      <p>Найдено: {view.list.totalElements}. Страница {view.list.page+1}.</p>
      {!view.list.items.length&&<p>Нет клиентов по текущему фильтру.</p>}
      {view.list.items.map(c=><div className="rm-panel" key={c.id}><strong>{c.type==='PERSON'?'Физлицо (PII скрыты)':c.companyLabel??'Компания'}</strong><p>{c.type} · {c.status} · v{c.rowVersion}</p><small>{c.id}</small>{c.status==='ACTIVE'&&(c.type==='COMPANY'||view.permissions.includes('CRM_PII_READ'))&&<button onClick={()=>void session.loadCrm(view.list.page,view.filter,c.id)}>{c.type==='COMPANY'?'Открыть компанию':'Открыть физлицо'}</button>}{view.permissions.includes('CRM_WRITE')&&!hold&&<button onClick={()=>void session.customerLifecycle(c.id,c.status==='ARCHIVED')}>{c.status==='ARCHIVED'?'Восстановить клиента':'Архивировать клиента'}</button>}</div>)}
      <div className="rm-actions"><button disabled={view.list.page===0} onClick={()=>void session.loadCrm(view.list.page-1,view.filter)}>Предыдущие клиенты</button><button disabled={view.list.page+1>=view.list.totalPages} onClick={()=>void session.loadCrm(view.list.page+1,view.filter)}>Следующие клиенты</button></div>
      {view.permissions.includes('CRM_WRITE')&&!hold&&<form data-view-id="CRM-P03" aria-label="Создание компании" onSubmit={e=>save(e)}><h4>Новая компания</h4><label className="rm-field">Наименование юридического лица<input name="name" required maxLength={200}/></label><button type="submit">Создать компанию</button><p>KATO не задан: выбор из справочника в следующем инкременте.</p></form>}
      {view.permissions.includes('CRM_WRITE')&&view.permissions.includes('CRM_PII_READ')&&!hold&&<form data-view-id="CRM-P02" aria-label="Создание физлица" onSubmit={e=>save(e,false,true)}><label className="rm-field">ФИО<input name="name" required maxLength={200}/></label><button type="submit">Создать физлицо</button><p>Необходим активный ключ шифрования предприятия.</p></form>}
      {view.detail&&<section data-view-id="CRM-P04" aria-label={view.detail.type==='COMPANY'?'Карточка компании':'Карточка физлица'}><h4>{view.detail.name}</h4><p>{view.detail.id} · {view.detail.status} · v{view.detail.rowVersion}</p><p>KATO: {view.detail.katoCode??'не задан'}</p>
        {view.permissions.includes('CRM_WRITE')&&!hold&&<form aria-label="Изменение компании" onSubmit={e=>save(e,true,view.detail?.type==='PERSON')}><label className="rm-field">Новое название<input name="name" required maxLength={200} defaultValue={view.detail.name}/></label><button type="submit">Сохранить компанию</button></form>}
        <section data-view-id="CRM-P17" aria-label="История клиента"><h4>История клиента</h4><ul>{view.history.map(h=><li key={h.id}>{h.action} · v{h.newVersion} · {new Date(h.occurredAt).toLocaleString('ru-RU')}</li>)}</ul>{!view.history.length&&<p>Нет событий в истории.</p>}</section>
        <section data-view-id="CRM-P05" aria-label="Контакты клиента"><h4>Контакты</h4>
        {!view.contacts&&<p>Необходим CRM_PII_READ.</p>}
        {view.contacts&&<>
          {view.contacts.items.map(c=><div className="rm-panel" key={c.id}><strong>{c.name??'Без имени'}</strong><p>{c.email??'—'} · {c.phone??'—'} · {c.status} · v{c.rowVersion}</p>
          {view.permissions.includes('CRM_WRITE')&&!hold&&<>{c.status==='ACTIVE'&&<form aria-label="Изменение контакта" onSubmit={e=>{e.preventDefault();const d=new FormData(e.currentTarget);void session.contactCommand('update',c.id,String(d.get('name')??''),String(d.get('email')??'').trim()||null,String(d.get('phone')??'').trim()||null);}}><label>Имя<input name="name" required maxLength={200} defaultValue={c.name??''}/></label><label>Email<input name="email" type="email" maxLength={320} defaultValue={c.email??''}/></label><label>Телефон<input name="phone" maxLength={50} defaultValue={c.phone??''}/></label><button type="submit">Сохранить контакт</button></form>}<button onClick={()=>void session.contactCommand(c.status==='ACTIVE'?'archive':'restore',c.id)}>{c.status==='ACTIVE'?'Архивировать контакт':'Восстановить контакт'}</button></>}
          </div>)}
          <button disabled={view.contacts.page===0} onClick={()=>void session.loadCrm(view.list.page,view.filter,view.detail?.id??null,(view.contacts?.page??0)-1,view.interactions?.page??0)}>Предыдущие контакты</button>
          <button disabled={view.contacts.page+1>=view.contacts.totalPages} onClick={()=>void session.loadCrm(view.list.page,view.filter,view.detail?.id??null,(view.contacts?.page??0)+1,view.interactions?.page??0)}>Следующие контакты</button>
          {view.permissions.includes('CRM_WRITE')&&!hold&&<form aria-label="Создание контакта" onSubmit={e=>{e.preventDefault();const d=new FormData(e.currentTarget);void session.contactCommand('create',null,String(d.get('name')??''),String(d.get('email')??'').trim()||null,String(d.get('phone')??'').trim()||null);}}><label>Имя<input name="name" required maxLength={200}/></label><label>Email<input name="email" type="email" maxLength={320}/></label><label>Телефон<input name="phone" maxLength={50}/></label><button type="submit">Добавить контакт</button></form>}
        </>}
        </section>
        <section data-view-id="CRM-P09" aria-label="Взаимодействия клиента"><h4>Взаимодействия</h4>
          {view.interactions?.items.map(i=><div key={i.id} className="rm-panel"><p>{i.kind} · {i.status} · {new Date(i.occurredAt).toLocaleString('ru-RU')}</p>
          {i.status==='OPEN'&&!hold&&['TASK_READ','TASK_MANAGE','TASK_EXECUTE'].every(p=>view.permissions.includes(p))&&<form data-view-id="CRM-P10" aria-label="Follow-up себе" onSubmit={e=>{e.preventDefault();const d=new FormData(e.currentTarget);const title=taskTitles.find(t=>t===d.get('title'));const due=new Date(String(d.get('due')??''));if(title&&Number.isFinite(due.getTime()))void session.createFollowup(i.id,title,due.toISOString());}}><label>Вид задачи<select name="title">{taskTitles.map(t=><option key={t} value={t}>{titleLabels[t]}</option>)}</select></label><label>Срок<input name="due" type="datetime-local" required/></label><button type="submit">Создать follow-up себе</button></form>}
          </div>)}
          {view.interactions&&<><button disabled={view.interactions.page===0} onClick={()=>void session.loadCrm(view.list.page,view.filter,view.detail?.id??null,view.contacts?.page??0,(view.interactions?.page??0)-1)}>Предыдущие взаимодействия</button><button disabled={view.interactions.page+1>=view.interactions.totalPages} onClick={()=>void session.loadCrm(view.list.page,view.filter,view.detail?.id??null,view.contacts?.page??0,(view.interactions?.page??0)+1)}>Следующие взаимодействия</button></>}
          {view.permissions.includes('CRM_WRITE')&&!hold&&<form aria-label="Новое взаимодействие" onSubmit={e=>{e.preventDefault();const k=interactionKinds.find(x=>x===new FormData(e.currentTarget).get('kind'));if(k)void session.recordInteraction(k);}}><label>Вид взаимодействия<select name="kind">{interactionKinds.map(k=><option key={k}>{k}</option>)}</select></label><button type="submit">Записать взаимодействие</button></form>}
          {view.followupId&&<p role="status">Связь follow-up подтверждена: {view.followupId}. Откройте «Мои задачи».</p>}
        </section>
        <p>Договоры, заказы, документы и полный список связанных задач ещё не подключены.</p>
      </section>}
    </section>}
    {view?.kind==='tasks'&&<section data-view-id="TSK-P01" aria-label="Мои задачи">
      <h3>{view.manager?'Очередь руководителя':'Мои задачи'}</h3><div className="rm-actions"><button onClick={()=>void session.loadTasks()}>Мой список</button>{view.permissions.includes('TASK_MANAGE')&&<button data-view-id="TSK-P08" onClick={()=>void session.loadTasks(0,undefined,null,true)}>Очередь руководителя</button>}</div>
      {view.confirmed&&<p role="status">Задача подтверждена повторным чтением.</p>}
      <form aria-label="Фильтр задач" onSubmit={e=>{e.preventDefault();const v=new FormData(e.currentTarget).get('state');void session.loadTasks(0,taskStates.find(s=>s===v),null,view.manager);}}>
        <label className="rm-field">Состояние задачи<select name="state" defaultValue={view.filter??''}><option value="">Все</option>{taskStates.map(s=><option key={s}>{s}</option>)}</select></label><button type="submit">Найти задачи</button>
      </form>
      {!view.items.length&&<p>Нет задач по текущему фильтру.</p>}
      {view.items.map(t=><div className="rm-panel" key={t.id}><strong>{titleLabels[t.title as TaskTitle]??t.title}</strong><p>{t.state} · {new Date(t.dueAt).toLocaleString('ru-RU')} · v{t.version}</p><small>{t.id}</small><button onClick={()=>void session.loadTasks(view.offset,view.filter,t.id,view.manager)}>Открыть задачу</button></div>)}
      <div className="rm-actions"><button disabled={view.offset===0} onClick={()=>void session.loadTasks(Math.max(0,view.offset-20),view.filter,null,view.manager)}>Предыдущие задачи</button><button disabled={view.items.length!==20||view.offset>=100000} onClick={()=>void session.loadTasks(view.offset+20,view.filter,null,view.manager)}>Следующие задачи</button></div>
      {!view.userId&&<p>Для создания и исполнения нужен подтверждённый собственный профиль. Список доступен при TASK_READ.</p>}
      {view.userId&&view.permissions.includes('TASK_MANAGE')&&view.permissions.includes('TASK_EXECUTE')&&!hold&&<form data-view-id="TSK-P03" aria-label="Создание задачи себе" onSubmit={e=>{e.preventDefault();const data=new FormData(e.currentTarget);const title=taskTitles.find(t=>t===data.get('title'));const due=new Date(String(data.get('dueAt')??''));if(title&&Number.isFinite(due.getTime()))void session.createOwnTask(title,due.toISOString());}}>
        <h4>Новая задача себе</h4><label className="rm-field">Вид задачи<select name="title">{taskTitles.map(t=><option key={t} value={t}>{titleLabels[t]}</option>)}</select></label><label className="rm-field">Срок (локальное время браузера)<input name="dueAt" type="datetime-local" required/></label><button type="submit">Создать задачу себе</button>
      </form>}
      {view.userId&&view.permissions.includes('TENANT_RBAC_MANAGE')&&view.permissions.includes('TASK_MANAGE')&&!hold&&<section data-view-id="TSK-P07" aria-label="Назначение подчинённым"><h4>Прямые подчинённые с TASK_EXECUTE</h4><button onClick={()=>void session.loadTasks(view.offset,view.filter,null,view.manager,0)}>Загрузить исполнителей</button>
      {view.recipientPages>0&&<><p>Страница реестра сотрудников {view.recipientPage+1} / {view.recipientPages}</p><button disabled={view.recipientPage===0} onClick={()=>void session.loadTasks(view.offset,view.filter,null,view.manager,view.recipientPage-1)}>Предыдущие исполнители</button><button disabled={view.recipientPage+1>=view.recipientPages} onClick={()=>void session.loadTasks(view.offset,view.filter,null,view.manager,view.recipientPage+1)}>Следующие исполнители</button></>}
      {!!view.recipients.length&&<form aria-label="Создание задачи сотруднику" onSubmit={e=>{e.preventDefault();const d=new FormData(e.currentTarget);const title=taskTitles.find(t=>t===d.get('title'));const due=new Date(String(d.get('due')??''));if(title&&Number.isFinite(due.getTime()))void session.createAssignedTask(String(d.get('assignee')??''),title,due.toISOString());}}><label>Исполнитель<select name="assignee">{view.recipients.map(id=><option key={id}>{id}</option>)}</select></label><label>Вид задачи<select name="title">{taskTitles.map(t=><option key={t} value={t}>{titleLabels[t]}</option>)}</select></label><label>Срок<input name="due" type="datetime-local" required/></label><button type="submit">Назначить задачу</button></form>}
      </section>}
      {view.detail&&<section data-view-id="TSK-P04" aria-label="Карточка задачи"><h4>{titleLabels[view.detail.title as TaskTitle]??view.detail.title}</h4><p>{view.detail.state} · v{view.detail.version}</p><p>Срок: {new Date(view.detail.dueAt).toLocaleString('ru-RU')}</p><p>Исполнитель: {view.detail.assigneeUserId}</p>
        <section data-view-id="TSK-P09" aria-label="История задачи"><h4>История</h4><ul>{view.history.map(h=><li key={h.id}>{h.action} · v{h.newVersion} · {new Date(h.occurredAt).toLocaleString('ru-RU')}</li>)}</ul></section>
        {view.link&&<p data-view-id="TSK-P11">CRM-взаимодействие: {view.link.interactionId}</p>}
        {view.permissions.includes('TASK_MANAGE')&&['OPEN','IN_PROGRESS','BLOCKED'].includes(view.detail.state)&&!hold&&<form data-view-id="TSK-P06" aria-label="Изменение срока" onSubmit={e=>{e.preventDefault();const due=new Date(String(new FormData(e.currentTarget).get('due')??''));if(Number.isFinite(due.getTime()))void session.rescheduleTask(due.toISOString());}}><label>Новый срок<input name="due" type="datetime-local" required/></label><button type="submit">Изменить срок</button></form>}
        {!view.manager&&view.permissions.includes('TASK_EXECUTE')&&view.userId===view.detail.assigneeUserId&&!hold&&<div data-view-id="TSK-P05" className="rm-actions">{(Object.keys(taskTransitions) as TaskMove[]).filter(a=>taskTransitions[a][0]===view.detail?.state).map(a=><button key={a} onClick={()=>void session.moveTask(a)}>{moveLabels[a]}</button>)}</div>}
      </section>}
    </section>}
  </section>;
}
