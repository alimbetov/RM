import type {FormEvent} from 'react';
import {taskTitles,taskStates,taskTransitions} from '../api/nativeIam';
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
  function save(e:FormEvent<HTMLFormElement>,edit=false){e.preventDefault();void session.saveCompany(String(new FormData(e.currentTarget).get('name')??''),edit);}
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
      {view.list.items.map(c=><div className="rm-panel" key={c.id}><strong>{c.type==='PERSON'?'Физлицо (PII скрыты)':c.companyLabel??'Компания'}</strong><p>{c.type} · {c.status} · v{c.rowVersion}</p><small>{c.id}</small>{c.type==='COMPANY'&&c.status==='ACTIVE'&&<button onClick={()=>void session.loadCrm(view.list.page,view.filter,c.id)}>Открыть компанию</button>}</div>)}
      <div className="rm-actions"><button disabled={view.list.page===0} onClick={()=>void session.loadCrm(view.list.page-1,view.filter)}>Предыдущие клиенты</button><button disabled={view.list.page+1>=view.list.totalPages} onClick={()=>void session.loadCrm(view.list.page+1,view.filter)}>Следующие клиенты</button></div>
      {view.permissions.includes('CRM_WRITE')&&!hold&&<form data-view-id="CRM-P03" aria-label="Создание компании" onSubmit={e=>save(e)}><h4>Новая компания</h4><label className="rm-field">Наименование юридического лица<input name="name" required maxLength={200}/></label><button type="submit">Создать компанию</button><p>KATO не задан: выбор из справочника в следующем инкременте.</p></form>}
      {view.detail&&<section data-view-id="CRM-P04" aria-label="Карточка компании"><h4>{view.detail.name}</h4><p>{view.detail.id} · {view.detail.status} · v{view.detail.rowVersion}</p><p>KATO: {view.detail.katoCode??'не задан'}</p>
        {view.permissions.includes('CRM_WRITE')&&!hold&&<form aria-label="Изменение компании" onSubmit={e=>save(e,true)}><label className="rm-field">Новое название<input name="name" required maxLength={200} defaultValue={view.detail.name}/></label><button type="submit">Сохранить компанию</button></form>}
        <p>Базовая карточка; контакты, договоры, история и связи ещё не интегрированы.</p>
      </section>}
    </section>}
    {view?.kind==='tasks'&&<section data-view-id="TSK-P01" aria-label="Мои задачи">
      <h3>Мои задачи</h3>
      {view.confirmed&&<p role="status">Задача подтверждена повторным чтением.</p>}
      <form aria-label="Фильтр задач" onSubmit={e=>{e.preventDefault();const v=new FormData(e.currentTarget).get('state');void session.loadTasks(0,taskStates.find(s=>s===v));}}>
        <label className="rm-field">Состояние задачи<select name="state" defaultValue={view.filter??''}><option value="">Все</option>{taskStates.map(s=><option key={s}>{s}</option>)}</select></label><button type="submit">Найти задачи</button>
      </form>
      {!view.items.length&&<p>Нет задач по текущему фильтру.</p>}
      {view.items.map(t=><div className="rm-panel" key={t.id}><strong>{titleLabels[t.title as TaskTitle]??t.title}</strong><p>{t.state} · {new Date(t.dueAt).toLocaleString('ru-RU')} · v{t.version}</p><small>{t.id}</small><button onClick={()=>void session.loadTasks(view.offset,view.filter,t.id)}>Открыть задачу</button></div>)}
      <div className="rm-actions"><button disabled={view.offset===0} onClick={()=>void session.loadTasks(Math.max(0,view.offset-20),view.filter)}>Предыдущие задачи</button><button disabled={view.items.length!==20||view.offset>=100000} onClick={()=>void session.loadTasks(view.offset+20,view.filter)}>Следующие задачи</button></div>
      {!view.userId&&<p>Для создания и исполнения нужен подтверждённый собственный профиль. Список доступен при TASK_READ.</p>}
      {view.userId&&view.permissions.includes('TASK_MANAGE')&&view.permissions.includes('TASK_EXECUTE')&&!hold&&<form data-view-id="TSK-P03" aria-label="Создание задачи себе" onSubmit={e=>{e.preventDefault();const data=new FormData(e.currentTarget);const title=taskTitles.find(t=>t===data.get('title'));const due=new Date(String(data.get('dueAt')??''));if(title&&Number.isFinite(due.getTime()))void session.createOwnTask(title,due.toISOString());}}>
        <h4>Новая задача себе</h4><label className="rm-field">Вид задачи<select name="title">{taskTitles.map(t=><option key={t} value={t}>{titleLabels[t]}</option>)}</select></label><label className="rm-field">Срок (локальное время браузера)<input name="dueAt" type="datetime-local" required/></label><button type="submit">Создать задачу себе</button>
      </form>}
      {view.detail&&<section data-view-id="TSK-P04" aria-label="Карточка задачи"><h4>{titleLabels[view.detail.title as TaskTitle]??view.detail.title}</h4><p>{view.detail.state} · v{view.detail.version}</p><p>Срок: {new Date(view.detail.dueAt).toLocaleString('ru-RU')}</p><p>Исполнитель: {view.detail.assigneeUserId}</p>
        {view.permissions.includes('TASK_EXECUTE')&&view.userId===view.detail.assigneeUserId&&!hold&&<div data-view-id="TSK-P05" className="rm-actions">{(Object.keys(taskTransitions) as TaskMove[]).filter(a=>taskTransitions[a][0]===view.detail?.state).map(a=><button key={a} onClick={()=>void session.moveTask(a)}>{moveLabels[a]}</button>)}</div>}
      </section>}
    </section>}
  </section>;
}
