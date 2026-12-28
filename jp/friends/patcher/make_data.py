import zipfile,struct,sys
# usage: make_data.py v0.1.apk built-by-build.py.apk data_dir/
A,B,D=sys.argv[1:4]
a,b=zipfile.ZipFile(A),zipfile.ZipFile(B)
def delta(old,new,K=16):
    idx={}
    for i in range(0,len(old)-K+1,4): idx.setdefault(old[i:i+K],i)
    out=bytearray(); lit=bytearray(); i=0; total=0
    def flush():
        nonlocal total
        if lit:
            out.extend(b'I'+struct.pack('>i',len(lit))+lit); total+=len(lit); lit.clear()
    while i<len(new):
        j=idx.get(new[i:i+K])
        if j is None: lit.append(new[i]); i+=1; continue
        s=j; t=i
        while lit and s>0 and old[s-1]==new[t-1]: lit.pop(); s-=1; t-=1
        n=(i-t)+K
        while t+n<len(new) and s+n<len(old) and old[s+n]==new[t+n]: n+=1
        flush(); out.extend(b'C'+struct.pack('>ii',s,n)); i=t+n
    flush(); return bytes(out),total
for name,f in (('lib/armeabi/libZombieCafeAndroid.so','lib.delta'),):
    d,t=delta(a.read(name),b.read(name)); open(D+f,'wb').write(d); print(name,'delta',len(d),'new bytes',t)
open(D+'classes2.dex','wb').write(b.read('classes2.dex'))
# also copy ../smali.patch into data_dir before packing patcher.jar
