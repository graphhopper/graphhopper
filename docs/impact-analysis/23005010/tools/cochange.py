import subprocess, sys, collections
targets = sys.argv[1:]
for t in targets:
    out = subprocess.run(["git","log","--format=@@%h","--name-only","--follow","--",t],capture_output=True,text=True).stdout
    commits=[c for c in out.split("@@") if c.strip()]
    hashes=[c.split("\n")[0] for c in commits]
    cnt=collections.Counter()
    for h in hashes:
        files=subprocess.run(["git","show","--format=","--name-only",h],capture_output=True,text=True).stdout.split()
        for f in set(files):
            if not f.endswith(t.split("/")[-1]): cnt[f]+=1
    print(f"\n### {t}  (commits touching it: {len(hashes)})")
    for f,n in cnt.most_common(12):
        print(f"  {n:3d}  {100*n/len(hashes):5.1f}%  {f}")
