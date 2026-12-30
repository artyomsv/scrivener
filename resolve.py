import re,sys
def res(path, fn):
    s=open(path,encoding='utf-8',newline='').read()
    pat=re.compile(r'<<<<<<< HEAD\n(.*?)\|\|\|\|\|\|\| [0-9a-f]+\n(.*?)=======\n(.*?)>>>>>>> origin/master\n',re.S)
    n=[0]
    def r(m):
        n[0]+=1
        return fn(n[0],m.group(1),m.group(3))
    s2=pat.sub(r,s)
    assert '<<<<<<<' not in s2, path
    open(path,'w',encoding='utf-8',newline='').write(s2)
    print(path,n[0])
D='vault-service/src/main/java/docvault/service/document/'
# spec: master rows for GET and PATCH, our row for DELETE
def spec(i,o,t):
    tl=t.splitlines(True); ol=o.splitlines(True)
    return tl[0]+tl[1]+ol[2]
res('docs/spec/03-api.md',spec)
res('vault-service/src/main/java/docvault/service/web/Route.java',lambda i,o,t:t)
res('vault-service/src/test/java/docvault/service/web/IsolationTest.java',lambda i,o,t:t)
def iso(i,o,t):
    tl=t.splitlines(True)
    # documentChange (4 lines), documentDelete, then the rest
    return ''.join(tl[:4])+o+''.join(tl[4:])
res('vault-service/src/test/resources/isolation.yaml',iso)
def up(i,o,t):
    if i==1: return o+t
    if i==2: return '/** The paths of uploads: the announcement, the content, what became of it, and the deletion. */\n'
    if i==3: return ('            Announcements announcements,\n            UploadContents contents,\n            Uploads uploads,\n            Paging paging,\n            DocumentDeletion deletion,\n            CurrentVertxRequest request) {\n')
    if i==4: return t+o
    raise Exception(i)
res(D+'UploadResource.java',up)
