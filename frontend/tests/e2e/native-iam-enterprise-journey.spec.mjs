import {test,expect} from '@playwright/test';
test.skip(process.env.RM_RUN_NATIVE_IAM!=='true','Explicit HTTPS qualification only');
test.use({trace:'off',video:'off',screenshot:'off',ignoreHTTPSErrors:false});
const phase=page=>page.getByTestId('session-phase');
const button=(page,name)=>page.getByRole('button',{name,exact:true});
const originPath=(page,path)=>new URL('../api/v1/'+path,page.url()).pathname;
async function call(page,path,method='GET',data){
  return page.evaluate(async ({path,method,data})=>{
    const headers={Accept:'application/json'};
    if(method!=='GET'){
      const csrf=await fetch(new URL('../api/v1/iam/auth/csrf',location.href),{credentials:'same-origin',cache:'no-store',redirect:'error'});
      if(csrf.status!==200)throw Error('CSRF fixture unavailable');
      const token=await csrf.json();headers['X-RM-CSRF']=token.token;
    }
    if(data!==undefined)headers['Content-Type']='application/json';
    const r=await fetch(path,{method,headers,credentials:'same-origin',cache:'no-store',redirect:'error',body:data===undefined?undefined:JSON.stringify(data)});
    const body=r.headers.get('content-type')?.includes('json')?await r.json():null;
    return {status:r.status,body};
  },{path:originPath(page,path),method,data});
}
async function login(page,email,password,baseURL){
  await page.goto(new URL('app/#iam-qualification',baseURL).href);
  await expect(page.getByTestId('iam-qualification')).toBeVisible();
  await button(page,'Проверить сессию').click();await expect(phase(page)).toHaveText('anonymous');
  const form=page.getByRole('form',{name:'Вход',exact:true});
  await form.getByLabel('Email',{exact:true}).fill(email);
  await form.getByLabel('Пароль',{exact:true}).fill(password);
  await button(form,'Войти').click();await expect(phase(page)).toHaveText('ready');
}
async function choose(page,name){
  await page.getByTestId('tenant-choice').filter({hasText:name}).click();
  await expect(phase(page)).toHaveText('selected');
  await expect(page.getByTestId('selected-tenant')).toContainText(name);
}
test('real packaged HTTPS owner and employee enrollment, RBAC, scope and logout',async({browser,baseURL})=>{
  test.setTimeout(300000);
  if(!baseURL||new URL(baseURL).protocol!=='https:')throw Error('HTTPS required');
  const password=process.env.RM_FE_IAM_PASSWORD,kato=process.env.RM_FE_IAM_KATO;
  if(!password||!kato)throw Error('Disposable fixtures required');
  const ownerContext=await browser.newContext({ignoreHTTPSErrors:false,viewport:{width:1440,height:900}});
  const employeeContext=await browser.newContext({ignoreHTTPSErrors:false,viewport:{width:1440,height:900}});
  try{
    const owner=await ownerContext.newPage(), employee=await employeeContext.newPage();
    const errors=[];for(const p of [owner,employee])p.on('pageerror',()=>errors.push('pageerror'));
    await login(owner,'frontend-owner@example.test',password,baseURL);
    await login(employee,'frontend-employee@example.test',password,baseURL);
    const create=owner.getByRole('form',{name:'Создание предприятия'});
    await create.getByLabel('Юридическое название').fill('Browser Qualification LLP');
    await create.getByLabel('Отображаемое название').fill('Browser Qualification');
    await button(create,'Создать предприятие').click();
    await expect(owner.getByTestId('tenant-choice')).toHaveCount(1);
    await choose(owner,'Browser Qualification');
    const tenants=await call(owner,'iam/me/tenants');expect(tenants.status).toBe(200);
    const tenant=tenants.body[0].tenantId;const iam='tenants/'+tenant+'/iam/';
    expect((await call(employee,iam+'me/access')).status).toBe(403);
    await employee.getByLabel('UUID предприятия от владельца').fill(tenant);
    await button(employee,'Выпустить код для приглашения').click();
    const share=employee.getByLabel('Одноразовый код');
    await expect(share).toBeVisible();
    const token=await share.inputValue();expect(token.length).toBe(43);
    await owner.getByLabel('Код сотрудника',{exact:true}).fill(token);
    await button(owner,'Использовать код').click();
    await expect(owner.getByText('Приглашение создано. Сотрудник должен принять его отдельно.')).toBeVisible();
    await button(employee,'Загрузить приглашения').click();
    await button(employee,'Принять приглашение').click();
    await expect(employee.getByTestId('tenant-choice')).toHaveCount(1);
    await choose(employee,'Browser Qualification');
    const members=await call(owner,iam+'members/search?page=0&size=20');expect(members.status).toBe(200);
    const staff=members.body.items.find(m=>m.membershipRole==='MEMBER'&&m.status==='ACTIVE');
    if(!staff)throw Error('Active employee required');
    expect((await call(employee,iam+'roles')).status).toBe(403);
    await button(owner,'Загрузить полномочия').click();
    await owner.getByLabel('Код роли').fill('BROWSER_WORKER');
    await owner.getByLabel('Название роли').fill('Browser Worker');
    await button(owner,'Создать роль').click();
    await expect(owner.getByText('Browser Worker · BROWSER_WORKER',{exact:true})).toBeVisible();
    await button(owner,'Открыть полномочия').click();
    const matrix=owner.getByRole('region',{name:'Матрица полномочий'});
    for(const permission of ['CRM_READ','CRM_WRITE','TASK_READ','TASK_MANAGE','TASK_EXECUTE','CATALOG_READ','CATALOG_WRITE','CATALOG_PRICE_MANAGE','CATALOG_PUBLISH','STOREFRONT_OFFER_MANAGE','STOREFRONT_OFFER_PUBLISH','ORGANIZATION_LOCATION_READ','ORGANIZATION_LOCATION_WRITE']){
      await matrix.getByRole('checkbox',{name:permission,exact:true}).check();
      await expect(matrix.getByRole('checkbox',{name:permission,exact:true})).toBeChecked();
    }
    await button(owner,'Назначить себе рабочую роль').click();
    await expect(owner.getByRole('region',{name:'Мой эффективный доступ'})).toContainText('BROWSER_WORKER');
    const employeeCard=owner.getByRole('region',{name:'Назначение ролей сотрудникам'}).locator('div.rm-panel').filter({hasText:staff.userId});
    await employeeCard.getByRole('checkbox',{name:'Browser Worker',exact:true}).check();
    await expect(employeeCard.getByRole('checkbox',{name:'Browser Worker',exact:true})).toBeChecked();
    await button(employee,'Загрузить полномочия').click();
    await expect(employee.getByRole('region',{name:'Мой эффективный доступ'})).toContainText('CRM_READ');
    // Warehouse creation is setup through its existing owner-authorized API, not a UI qualification claim.
    const warehouse=await call(owner,'tenants/'+tenant+'/organization/locations','POST',{type:'WAREHOUSE',name:'Browser Warehouse',katoCode:kato,addressLine:'Disposable CI'});
    expect(warehouse.status).toBe(201);
    await button(owner,'Загрузить склады и сотрудников').click();
    const scope=owner.getByRole('region',{name:'Складские назначения'});
    await button(scope,'Browser Warehouse · ACTIVE').click();
    await scope.getByRole('button',{name:staff.userId+' · ACTIVE',exact:true}).click();
    await button(scope,'Назначить склад').click();
    await expect(scope.getByText('Складское назначение подтверждено серверным чтением.')).toBeVisible();
    const scopes=await call(owner,iam+'members/'+staff.userId+'/warehouse-scopes?page=0&size=20');expect(scopes.status).toBe(200);
    expect(scopes.body.items.some(s=>s.warehouseId===warehouse.body.id&&s.state==='ACTIVE')).toBe(true);
    await button(scope,'Отозвать назначение').click();
    await expect(scope.getByText('Складское назначение подтверждено серверным чтением.')).toBeVisible();
    const revoked=await call(owner,iam+'members/'+staff.userId+'/warehouse-scopes?page=0&size=20');
    expect(revoked.body.items.some(s=>s.warehouseId===warehouse.body.id&&s.state==='REVOKED')).toBe(true);
    // Product vertical slice. All commands below originate in the React candidate.
    await button(owner,'CRM — Клиенты').click();
    const crm=owner.getByRole('region',{name:'Реестр клиентов'});
    await crm.getByLabel('Наименование юридического лица').fill('Browser Customer LLP');
    await button(crm,'Создать компанию').click();
    const company=crm.getByRole('region',{name:'Карточка компании'});
    await expect(company).toContainText('Browser Customer LLP');
    await expect(crm.getByText('Компания подтверждена повторным чтением.')).toBeVisible();
    await company.getByLabel('Новое название').fill('Browser Customer Updated LLP');
    await button(company,'Сохранить компанию').click();
    await expect(company).toContainText('Browser Customer Updated LLP');
    await expect(company).toContainText('v1');
    await button(employee,'CRM — Клиенты').click();
    await expect(employee.getByRole('region',{name:'Реестр клиентов'})).toContainText('Browser Customer Updated LLP');
    // Test fixture initializes the existing own profile endpoint; not a profile UI claim.
    const profile=await call(owner,'iam/me/profile');
    if(profile.status===404)expect((await call(owner,'iam/me/profile','PUT',{displayName:'Browser Owner',phoneE164:null,expectedVersion:0})).status).toBe(200);
    else expect(profile.status).toBe(200);
    await button(owner,'Tasks — Мои задачи').click();
    const taskPanel=owner.getByRole('region',{name:'Мои задачи'});
    await taskPanel.getByLabel('Вид задачи').selectOption('Review order');
    await taskPanel.getByLabel('Срок (локальное время браузера)').fill(new Date(Date.now()+86400000).toISOString().slice(0,16));
    await button(taskPanel,'Создать задачу себе').click();
    const taskCard=taskPanel.getByRole('region',{name:'Карточка задачи'});
    await expect(taskCard).toContainText('OPEN');
    for(const [label,status,version] of [['Начать','IN_PROGRESS',1],['Заблокировать','BLOCKED',2],['Возобновить','IN_PROGRESS',3],['Завершить','COMPLETED',4]]){
      await button(taskCard,label).click();
      await expect(taskCard).toContainText(status+' · v'+version);
      await expect(taskPanel.getByText('Задача подтверждена повторным чтением.')).toBeVisible();
    }
    const taskList=await call(owner,'tenants/'+tenant+'/tasks?limit=20&offset=0');
    expect(taskList.status).toBe(200);
    const createdTask=taskList.body.find(t=>t.title==='Review order'&&t.state==='COMPLETED'&&t.version===4);
    expect(Boolean(createdTask)).toBe(true);
    expect((await call(employee,'tenants/'+tenant+'/tasks/'+createdTask.id)).status).toBe(403);
    // CRM R3: follow-up is an atomic owner command; the task link must be read back.
    await button(owner,'CRM — Клиенты').click();
    await button(crm,'Открыть компанию').click();
    const interactions=crm.getByRole('region',{name:'Взаимодействия клиента'});
    await interactions.getByLabel('Вид взаимодействия').selectOption('CALL');
    await button(interactions,'Записать взаимодействие').click();
    await expect(interactions).toContainText('CALL · OPEN');
    const follow=interactions.getByRole('form',{name:'Follow-up себе'});
    await follow.getByLabel('Вид задачи').selectOption('Prepare customer call');
    await follow.getByLabel('Срок',{exact:true}).fill(new Date(Date.now()+172800000).toISOString().slice(0,16));
    await button(follow,'Создать follow-up себе').click();
    await expect(interactions.getByText('Связь follow-up подтверждена:',{exact:false})).toBeVisible();
    await button(owner,'Tasks — Мои задачи').click();
    const followRow=taskPanel.locator('div.rm-panel').filter({hasText:'Подготовить звонок клиенту'});
    await button(followRow,'Открыть задачу').click();
    await button(taskCard,'Проверить CRM-связь').click();
    await expect(taskCard.getByText('CRM-взаимодействие:',{exact:false})).toBeVisible();
    await button(taskCard,'Начать').click();
    await expect(taskCard).toContainText('IN_PROGRESS · v1');
    await button(taskCard,'Завершить').click();
    await expect(taskCard).toContainText('COMPLETED · v2');
    // Catalog R3: real draft, price and root group; no publication or QR claim.
    await button(owner,'Catalog — Товары и услуги').click();
    const catalog=owner.getByRole('region',{name:'Каталог',exact:true});
    const newItem=catalog.getByRole('form',{name:'Создание позиции'});
    await newItem.getByLabel('SKU',{exact:true}).fill('BROWSER-SKU-1');
    await newItem.getByLabel('Название',{exact:true}).fill('Browser Product');
    await button(newItem,'Создать позицию').click();
    const sku=catalog.getByRole('region',{name:'Карточка SKU'});
    await expect(sku).toContainText('Browser Product');
    await expect(sku).toContainText('DRAFT · v0');
    const price=sku.getByRole('form',{name:'Новая цена'});
    await price.getByLabel('Сумма',{exact:true}).fill('123.4567');
    await price.getByLabel('Действует с (локальное время)').fill(new Date(Date.now()-86400000).toISOString().slice(0,16));
    await button(price,'Добавить цену').click();
    await expect(sku).toContainText('DRAFT · v1');
    await expect(sku.getByRole('region',{name:'История цен'})).toContainText('123.4567 KZT');
    const group=catalog.getByRole('form',{name:'Создание корневой группы'});
    await group.getByLabel('Код группы').fill('BROWSER-GROUP');
    await group.getByLabel('Название группы').fill('Browser Group');
    await button(group,'Создать корневую группу').click();
    await expect(catalog.getByRole('region',{name:'Группы каталога'})).toContainText('BROWSER-GROUP · Browser Group · rev1');
    await button(sku,'Назначить группу BROWSER-GROUP').click();
    await expect(sku).not.toContainText('Группа: не назначена');
    await button(sku,'Опубликовать SKU').click();
    await expect(sku).toContainText('PUBLISHED · v2');
    await button(sku,'Витрина и QR позиции').click();
    const store=sku.getByRole('region',{name:'Управление витриной'});
    await store.getByLabel('Slug',{exact:true}).fill('browser-store');
    await button(store,'Создать витрину').click();
    await expect(store).toContainText('browser-store · DRAFT · v0');
    await button(store,'Опубликовать витрину').click();
    await expect(store).toContainText('browser-store · PUBLISHED · v1');
    const createOffer=store.getByRole('form',{name:'Создание предложения KZT'});
    await createOffer.getByLabel('Название предложения').fill('Browser Offer');
    await createOffer.getByLabel('Цена предложения KZT').fill('125.5');
    await button(createOffer,'Создать предложение').click();
    const offer=store.getByRole('region',{name:'Карточка предложения'});
    await expect(offer).toContainText('DRAFT · 125.5 KZT · v0');
    await button(offer,'Опубликовать предложение').click();
    await expect(offer).toContainText('PUBLISHED · 125.5 KZT · v1');
    const qr=offer.getByRole('region',{name:'Публичная QR-ссылка'});
    await button(qr,'Выпустить QR reference').click();
    await expect(qr).toContainText('ACTIVE · поколение 1');
    const link=qr.getByRole('link',{name:'Открыть публичную проекцию (JSON)'});
    const first=await link.getAttribute('href');
    expect(first).toMatch(/\/api\/v1\/public\/storefront\/offers\/[A-Za-z0-9_-]{32}\?locale=ru$/);
    await button(qr,'Отозвать QR reference').click();
    await expect(qr).toContainText('REVOKED · поколение 1');
    await expect(link).toHaveCount(0);
    await button(qr,'Перевыпустить QR reference').click();
    await expect(qr).toContainText('ACTIVE · поколение 2');
    expect(await link.getAttribute('href')).not.toBe(first);
    // Management acceptance only; separate public gate and anonymous projection remain unqualified.
    await button(owner,'Загрузить полномочия').click();
    await employeeCard.getByRole('checkbox',{name:'Browser Worker',exact:true}).uncheck();
    await expect(employeeCard.getByRole('checkbox',{name:'Browser Worker',exact:true})).not.toBeChecked();
    await button(employee,'Загрузить полномочия').click();
    await expect(employee.getByRole('region',{name:'Мой эффективный доступ'})).not.toContainText('CRM_READ');
    // A second real enterprise, owned by the same owner but inaccessible to employee.
    await create.getByLabel('Юридическое название').fill('Browser Foreign LLP');
    await create.getByLabel('Отображаемое название').fill('Browser Foreign');
    await button(create,'Создать предприятие').click();
    await expect(owner.getByTestId('tenant-choice')).toHaveCount(2);
    await choose(owner,'Browser Foreign');
    const two=await call(owner,'iam/me/tenants');
    expect(two.status).toBe(200);
    const foreign=two.body.find(t=>t.displayName==='Browser Foreign')?.tenantId;
    expect(typeof foreign==='string'&&foreign!==tenant).toBe(true);
    const foreignIam='tenants/'+foreign+'/iam/';
    const foreignBefore=await call(owner,foreignIam+'roles');
    expect(foreignBefore.status).toBe(200);
    expect((await call(employee,foreignIam+'me/access')).status).toBe(403);
    expect((await call(employee,foreignIam+'members/search?page=0&size=20')).status).toBe(403);
    expect((await call(employee,foreignIam+'roles','POST',{code:'DENIED_ROLE',displayName:'Denied'})).status).toBe(403);
    const foreignAfter=await call(owner,foreignIam+'roles');
    expect(foreignAfter.status).toBe(200);
    expect(foreignAfter.body).toEqual(foreignBefore.body);
    await button(employee,'Проверить сессию').click();
    await expect(employee.getByTestId('tenant-choice')).toHaveCount(1);
    await expect(employee.getByTestId('tenant-choice')).not.toContainText('Browser Foreign');
    await choose(employee,'Browser Qualification');
    // Retain the disposable cookie only in memory, never log or persist its value.
    const saved=(await employeeContext.cookies()).find(c=>c.name==='__Host-rm-session');
    expect(Boolean(saved?.value&&saved.secure&&saved.httpOnly)).toBe(true);
    const second=await employeeContext.newPage();await second.goto(new URL('app/#iam-qualification',baseURL).href);
    await button(second,'Проверить сессию').click();await expect(phase(second)).toHaveText('ready');
    await button(employee,'Выйти').click();await expect(phase(employee)).toHaveText('anonymous');
    await button(second,'Проверить сессию').click();await expect(phase(second)).toHaveText('anonymous');
    const replay=await browser.newContext({ignoreHTTPSErrors:false});
    try {
      await replay.addCookies([saved]);
      const stale=await replay.newPage();
      await stale.goto(new URL('app/#iam-qualification',baseURL).href);
      // Real Chromium CA trust, no Node TLS bypass.
      expect((await call(stale,'iam/me/tenants')).status).toBe(401);
      await button(stale,'Проверить сессию').click();
      await expect(phase(stale)).toHaveText('anonymous');
      await expect(stale.getByTestId('tenant-choice')).toHaveCount(0);
    }finally{await replay.close();}
    expect(errors).toEqual([]);
    expect(await owner.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
  }finally{await employeeContext.close();await ownerContext.close();}
});
