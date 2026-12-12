export interface Page { id: string; title: string; module: string; workplaces: string[] }
export function visiblePages(pages: Page[], workplace: string, query: string): Page[] {
  const q = query.trim().toLocaleLowerCase('ru');
  return pages.filter(p => p.workplaces.includes(workplace) &&
    (!q || (p.title + ' ' + p.id + ' ' + p.module).toLocaleLowerCase('ru').includes(q)));
}
export function healthPath(location: URL, dev: boolean): string {
  if (dev) return '/api/v1/health';
  if (!location.pathname.endsWith('/app/') && !location.pathname.endsWith('/app/index.html'))
    throw new Error('Frontend must be opened under /app/');
  return new URL('../api/v1/health', location).pathname;
}
export function healthIsUp(body: unknown): boolean {
  return typeof body === 'object' && body !== null && 'status' in body &&
    'application' in body && body.status === 'UP' && body.application === 'RM';
}

export function parsePreviewRoute(hash: string, pages: Page[], workplaceIds: string[]): {workspace:string;page:string|null} {
  const m=/^#(WP-\d{2})(?:\/([A-Z]+-P\d+))?$/.exec(hash);
  const fallback=workplaceIds[0]??'WP-01';
  const workspace=m?.[1];
  if(!workspace||!workplaceIds.includes(workspace)) return {workspace:fallback,page:null};
  const page=pages.find(p=>p.id===m?.[2]&&p.workplaces.includes(workspace));
  return {workspace,page:page?.id??null};
}
