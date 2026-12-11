#!/usr/bin/env python3
"""Offline advisory runner timing from an exported GitHub Actions jobs API page.
No evidence admission, no runner settings mutation; incomplete listings stay incomplete.
"""
import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import re


def timestamp(value):
    if not isinstance(value, str):
        raise ValueError('missing timestamp')
    t = datetime.fromisoformat(value.replace('Z', '+00:00'))
    if t.tzinfo is None:
        raise ValueError('timezone required')
    return t.astimezone(timezone.utc)


def profile(payload, sha, run_id, attempt):
    if not re.fullmatch(r'[0-9a-f]{40}', sha) or type(run_id) is not int or run_id <= 0 or type(attempt) is not int or attempt <= 0:
        raise ValueError('invalid observation identity')
    jobs = payload['jobs']
    if not jobs or payload['total_count'] != len(jobs):
        raise ValueError('incomplete jobs listing')
    seen = set()
    rows = []
    for job in jobs:
        jid = job['id']
        if type(jid) is not int or jid <= 0 or jid in seen:
            raise ValueError('invalid or duplicate job ID')
        seen.add(jid)
        if (job['head_sha'], job['run_id'], job['run_attempt']) != (sha, run_id, attempt):
            raise ValueError('job identity mismatch')
        created = timestamp(job['created_at'])
        started = timestamp(job['started_at']) if job.get('started_at') else None
        ended = timestamp(job['completed_at']) if job.get('completed_at') else None
        status = job['status']
        if status not in {'queued', 'in_progress', 'completed'}:
            raise ValueError('unsupported job status')
        if (started and started < created) or (ended and (not started or ended < started)):
            raise ValueError('invalid timestamp order')
        if (status == 'completed') != bool(ended) or (status == 'in_progress' and not started):
            raise ValueError('inconsistent completion state')
        if status == 'queued' and started:
            raise ValueError('queued job already started')
        if (status == 'completed') != bool(job.get('conclusion')):
            raise ValueError('inconsistent conclusion')
        rows.append({'id': jid, 'name': job['name'], 'status': status,
                     'conclusion': job.get('conclusion'),
                     'creationToStartSeconds': (started-created).total_seconds() if started else None,
                     'executionSeconds': (ended-started).total_seconds() if ended else None})
    return {'schema':'RM-CI-RUNNER-ADVISORY/v1','sha':sha,'runId':run_id,'attempt':attempt,
            'admission':'NOT_ADMITTED','reuse':'FORBIDDEN',
            'scope':'single complete API page; job creation-to-start is not provider-internal queue telemetry',
            'observedJobs':len(rows),'allObservedCompleted':all(r['status']=='completed' for r in rows),
            'allObservedSuccessful':all(r['conclusion']=='success' for r in rows),
            'jobs':rows}


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('json_file',type=Path)
    p.add_argument('--sha',required=True)
    p.add_argument('--run-id',type=int,required=True)
    p.add_argument('--attempt',type=int,required=True)
    a=p.parse_args()
    print(json.dumps(profile(json.loads(a.json_file.read_text()),a.sha,a.run_id,a.attempt),indent=2))


if __name__=='__main__':
    main()
