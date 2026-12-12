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
  test.setTimeout(180000);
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
    for(const permission of ['CRM_READ','ORGANIZATION_LOCATION_READ','ORGANIZATION_LOCATION_WRITE']){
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
      const response=await replay.request.get(new URL('api/v1/iam/me/tenants',baseURL).href);
      expect(response.status()).toBe(401);
      const stale=await replay.newPage();
      await stale.goto(new URL('app/#iam-qualification',baseURL).href);
      await button(stale,'Проверить сессию').click();
      await expect(phase(stale)).toHaveText('anonymous');
      await expect(stale.getByTestId('tenant-choice')).toHaveCount(0);
    }finally{await replay.close();}
    expect(errors).toEqual([]);
    expect(await owner.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
  }finally{await employeeContext.close();await ownerContext.close();}
});
