"""Offline inference with the same portable assets as the Android app."""
import argparse
from pathlib import Path
import re
import numpy as np

ASSETS = Path(__file__).resolve().parents[1] / "MyApplication/app/src/main/assets"
KEYWORDS = "otp verify bank account urgent click lottery reward winner prize".split()

class Shield:
    def __init__(self, assets=ASSETS):
        self.vocab = {x:i for i,x in enumerate((assets/"terms.txt").read_text().splitlines())}
        self.clean_stop = set((assets/"clean_stopwords.txt").read_text().splitlines())
        self.tfidf_stop = set((assets/"tfidf_stopwords.txt").read_text().splitlines())
        data = (assets/"snn.bin").read_bytes()
        if data[:4] != b"SSN1" or len(self.vocab)!=900:
            raise ValueError("Invalid model")
        pos=4
        def take(n, dtype):
            nonlocal pos
            a=np.frombuffer(data,dtype=dtype,count=n,offset=pos).astype(np.dtype(dtype).newbyteorder("="))
            pos+=n*np.dtype(dtype).itemsize
            if not np.isfinite(a).all(): raise ValueError("Nonfinite parameter")
            return a
        self.idf=take(900,">f8"); self.scale=take(917,">f8"); self.offset=take(917,">f8")
        self.w1=take(128*917,">f4").reshape(128,917);self.b1=take(128,">f4")
        self.w2=take(256,">f4").reshape(2,128);self.b2=take(2,">f4")
        if pos!=len(data):raise ValueError("Unexpected model size")
    def features(self, raw):
        clean=" ".join(w for w in re.sub(r"[^a-z0-9\s]","",raw.lower()).split() if w not in self.clean_stop)
        tokens=[t for t in re.findall("[a-z0-9]{2,}",clean) if t not in self.tfidf_stop]
        x=np.zeros(917)
        for i in range(len(tokens)):
            for n in range(1,min(3,len(tokens)-i)+1):
                idx=self.vocab.get(" ".join(tokens[i:i+n]))
                if idx is not None:x[idx]+=1
        a=x[:900]; nonzero=a>0; a[nonzero]=(1+np.log(a[nonzero]))*self.idf[nonzero]
        norm=np.linalg.norm(a)
        if norm:a/=norm
        x[900:]=[int(any(k in clean for k in ("http","www"))),
                 int(any(k in clean for k in (".xyz",".top",".click",".gq",".work"))),
                 int(any(k in clean for k in ("bit.ly","tinyurl","t.co","goo.gl"))),
                 *[int(k in clean) for k in KEYWORDS],
                 len(clean)/200, sum(c.isdigit() for c in clean)/max(1,len(clean)),
                 sum(c.isupper() for c in clean)/max(1,len(clean)),int("!" in clean)]
        return (x*self.scale+self.offset).astype(np.float32)
    def spikes(self, x):
        times=(50*(np.float32(1)-x)).astype(int)
        m1=np.zeros(128,np.float32);m2=np.zeros(2,np.float32);count=np.zeros(2,int)
        for t in range(50):
            # Dense linear + leaky state with subtractive delayed reset.
            cur1=self.w1@(times==t).astype(np.float32)+self.b1
            m1=np.float32(.9)*m1+cur1-(m1>1).astype(np.float32)
            cur2=self.w2@(m1>1).astype(np.float32)+self.b2
            m2=np.float32(.9)*m2+cur2-(m2>1).astype(np.float32)
            count+=m2>1
        return count
    def analyze(self, raw):
        if not raw.strip() or len(raw)>5000:raise ValueError("Enter 1–5000 characters")
        ham,spam=map(int,self.spikes(self.features(raw)))
        t=raw.lower()
        request=any(k in t for k in ("share otp","send otp","update kyc","verify account","account blocked","pay now","claim reward","registration fee"))
        link=bool(re.search(r"(https?://|www\.)\S+",t))
        suspicious=link and any(k in t for k in (".xyz",".top",".click",".loan",".gq",".cf",".tk","bit.ly","tinyurl"))
        verdict="HIGH RISK" if spam>ham or suspicious or request and link else "CAUTION" if request or link or ham==spam else "LOWER RISK"
        return {"verdict":verdict,"ham_spikes":ham,"spam_spikes":spam}

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--message",help="Analyze a single example")
    args=parser.parse_args(); model=Shield()
    if args.message is not None:
        print(model.analyze(args.message));return
    while True:
        try: msg=input("SMS (quit to exit): ")
        except EOFError:break
        if msg.lower()=="quit":break
        try: print(model.analyze(msg))
        except ValueError as e: print(e)
if __name__=="__main__":main()
