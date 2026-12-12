import { useState } from 'react';
import definitions from './definitions.json';
import { samples, sampleKey, taskStates } from './fixtures';
import type { Sample } from './fixtures';
type Field = {path:string; label:string; control:string; required:boolean; options:string[]; format:string|null; maxLength:number|null; selector:string|null};
type Group = {operation:string; direction:string; fields:Field[]};
type Definition = {id:string;kind:string;layout:string;guard:string;links:string[];operations:string[];groups:Group[]};
const registry: Definition[] = definitions.pages;
export const implementedPages = new Set(registry.map(d=>d.id));
function fieldText(row: Sample, field: Field): string {
  const v = row[sampleKey(field.path)];
  if (field.control === 'scoped' || field.control === 'reference') return 'Не раскрывается в preview';
  return v === null || v === undefined ? '—' : typeof v === 'boolean' ? (v?'Да':'Нет') : v;
}
function InputField({field, value, onChange}:{field:Field;value:string;onChange:(v:string)=>void}) {
  const label=field.label+(field.required?' *':'');
  if (['system','reference','secret','scoped','selector'].includes(field.control)) return <label className="rm-field">{label}<input disabled placeholder={field.control==='selector'?'Источник и scope: HOLD':'Недоступно в preview'}/>{field.selector&&<small>{field.selector}</small>}</label>;
  if(field.options.length) return <label className="rm-field">{label}<select value={value} onChange={e=>onChange(e.target.value)}><option value="">Не выбрано</option>{field.options.map(x=><option key={x}>{x}</option>)}</select></label>;
  if(field.control==='checkbox') return <label className="rm-check"><input type="checkbox" checked={value==='true'} onChange={e=>onChange(e.target.checked?'true':'false')}/>{label}</label>;
  const type=field.format==='date-time'||field.control==='datetime'?'datetime-local':field.format==='date'||field.control==='date'?'date':field.control==='email'?'email':'text';
  return <label className="rm-field">{label}<input type={type} autoComplete="off" value={value} maxLength={field.maxLength??undefined} onChange={e=>onChange(e.target.value)}/></label>;
}
function DemoForm({group}:{group:Group}) {
  const [values,setValues]=useState<Record<string,string>>({});
  const editable=group.fields.filter(f=>!['system','reference','secret','scoped','selector'].includes(f.control));
  return <section className="rm-panel"><h3>{group.operation}</h3><p className="rm-muted">Поля из reviewed design. Только локальное редактирование; отправка отсутствует.</p><div className="rm-fields">
    {group.fields.map(f=><InputField key={f.path} field={f} value={values[f.path]??''} onChange={v=>setValues(old=>({...old,[f.path]:v}))}/>)}
  </div><div className="rm-actions"><button type="button" onClick={()=>setValues({})} disabled={!editable.length}>Очистить</button><button type="button" disabled>Отправить · HOLD</button></div></section>;
}
function DataGroup({group,rows,detail=false}:{group:Group;rows:Sample[];detail?:boolean}) {
  const fields=group.fields.filter(f=>f.control!=='system');
  if (!rows.length) return <section className="rm-panel"><h3>{group.operation}</h3><p role="status">Нет демонстрационных записей.</p></section>;
  return <section className="rm-panel"><h3>{group.operation}</h3>{detail?<dl className="rm-dl">{fields.map(f=><div key={f.path}><dt>{f.label}</dt><dd>{fieldText(rows[0]??{},f)}</dd></div>)}</dl>:<div className="rm-table-scroll" tabIndex={0} role="region" aria-label={'Таблица '+group.operation}><table><thead><tr>{fields.map(f=><th key={f.path} scope="col">{f.label}</th>)}</tr></thead><tbody>{rows.map((row,i)=><tr key={i}>{fields.map(f=><td key={f.path}>{fieldText(row,f)}</td>)}</tr>)}</tbody></table></div>}</section>;
}
function CustomerList({group}:{group:Group}) {
  const [type,setType]=useState(''); const [status,setStatus]=useState('ACTIVE'); const [name,setName]=useState(''); const [category,setCategory]=useState(''); const [offset,setOffset]=useState(0);
  const all=(samples.crmCustomerList??[]).filter(r=>(!type||r.type===type)&&(!status||r.status===status)&&(!name||String(r.companyLabel??'').toLowerCase().includes(name.toLowerCase()))&&(!category||r.categoryCode===category));
  const update=(setter:(s:string)=>void)=>(s:string)=>{setter(s);setOffset(0)};
  return <><div className="rm-panel rm-fields">
    <label className="rm-field">Тип<select value={type} onChange={e=>update(setType)(e.target.value)}><option value="">Все</option><option>PERSON</option><option>COMPANY</option></select></label>
    <label className="rm-field">Статус<select value={status} onChange={e=>update(setStatus)(e.target.value)}><option value="">Все</option><option>ACTIVE</option><option>ARCHIVED</option></select></label>
    <label className="rm-field">Название компании<input value={name} maxLength={100} onChange={e=>update(setName)(e.target.value)}/></label>
    <label className="rm-field">Категория<select value={category} onChange={e=>update(setCategory)(e.target.value)}><option value="">Все</option><option>RETAIL</option><option>WHOLESALE</option></select></label>
    <label className="rm-field">Регион<select disabled><option>Native KATO admission HOLD</option></select></label>
  </div><DataGroup group={group} rows={all.slice(offset,offset+2)}/><div className="rm-actions"><button disabled={offset===0} onClick={()=>setOffset(n=>Math.max(0,n-2))}>Назад</button><span>{all.length} записей · demo</span><button disabled={offset+2>=all.length} onClick={()=>setOffset(n=>n+2)}>Далее</button></div></>;
}
function TaskList({group}:{group:Group}) {
  const [state,setState]=useState(''); const [offset,setOffset]=useState(0);
  const all=(samples.taskNativeMine??[]).filter(r=>!state||r.state===state);
  return <><label className="rm-field">Состояние<select value={state} onChange={e=>{setState(e.target.value);setOffset(0)}}><option value="">Все</option>{taskStates.map(s=><option key={s}>{s}</option>)}</select></label><DataGroup group={group} rows={all.slice(offset,offset+3)}/><div className="rm-actions"><button disabled={offset===0} onClick={()=>setOffset(n=>Math.max(0,n-3))}>Назад</button><span>{all.length} задач · demo</span><button disabled={offset+3>=all.length} onClick={()=>setOffset(n=>n+3)}>Далее</button></div></>;
}
function TaskBoard() {
  return <div className="rm-board" aria-label="Доска задач">{taskStates.map(state=><section className="rm-lane" key={state}><h3>{state}</h3>{(samples.taskNativeMine??[]).filter(r=>r.state===state).map((r,i)=><article key={i}><strong>{r.title}</strong><small>{r.dueAt??'Без срока'}</small></article>)}</section>)}</div>;
}
export function PreviewPage({pageId,onNavigate,allowed}:{pageId:string;onNavigate:(id:string)=>void;allowed:Set<string>}) {
  const definition=registry.find(d=>d.id===pageId);
  if(!definition)return null;
  const groups=definition.groups;
  return <div className="rm-preview" data-testid={'preview-'+pageId}>
    <div className="rm-panel"><span className="rm-chip">NON-LIVE · {definition.kind}</span><p>{definition.layout}</p><small>{definition.guard}</small></div>
    {pageId==='TSK-P02'?<TaskBoard/>:groups.map((g,i)=>{
      if(g.direction==='query'&&['CRM-P01','TSK-P01'].includes(pageId))return null;
      if(g.direction==='response'&&pageId==='CRM-P01')return <CustomerList key={i} group={g}/>;
      if(g.direction==='response'&&pageId==='TSK-P01')return <TaskList key={i} group={g}/>;
      if(g.direction==='response')return <DataGroup key={i} group={g} rows={samples[g.operation]??[]} detail={['CRM-P04','CRM-P08','TSK-P04','ORG-P12'].includes(pageId)}/>;
      if(g.direction==='request'||g.direction==='query')return <DemoForm key={i} group={g}/>;
      return <section key={i} className="rm-panel"><h3>{g.operation}</h3><p>Контекст · HOLD</p></section>;
    })}
    <section className="rm-panel"><h3>Операции по проекту</h3><div className="rm-actions">{definition.operations.map(op=><button key={op} disabled title="Runtime admission HOLD">{op}</button>)}</div></section>
    {definition.links.length>0&&<section className="rm-panel"><h3>Связанные экраны</h3><div className="rm-actions">{definition.links.map(id=><button key={id} disabled={!allowed.has(id)} onClick={()=>onNavigate(id)}>{id}</button>)}</div></section>}
  </div>;
}
