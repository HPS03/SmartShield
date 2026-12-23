import json, subprocess, sys, tempfile, unittest
from pathlib import Path
import numpy as np

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"Code"))
from predict import Shield, ASSETS

MESSAGES=[
    "Your account blocked. Verify account now http://example.xyz",
    "Can we meet tomorrow for lunch?",
    "Please send the documents by Monday",
    "Congratulations! Claim reward at https://example.top",
    "Your OTP is 123456. Never share it.",
    "Pay now to avoid disconnection www.example.xyz",
    "Hi mum, I reached home safely.",
    "Meeting is scheduled at 3 PM, see you there!",
    "verify verify your account",
    "Update KYC now at https://example.com",
    "   Hello, how are you?   ",
    "नमस्ते hello"
]

class PortableTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):cls.model=Shield()
    def test_features(self):
        for m in MESSAGES:
            x=self.model.features(m)
            self.assertEqual(x.shape,(917,))
            self.assertTrue(np.isfinite(x).all())
    def test_risk_and_invalid(self):
        self.assertEqual(self.model.analyze(MESSAGES[0])["verdict"],"HIGH RISK")
        self.assertEqual(self.model.analyze(MESSAGES[1])["verdict"],"LOWER RISK")
        for m in ["","   ","a"*5001]:
            with self.assertRaises(ValueError):self.model.analyze(m)
    def test_java_parity(self):
        source=(ROOT/"MyApplication/app/src/main/java/com/example/myapplication/ShieldEngine.java").read_text()
        source=source.replace("package com.example.myapplication;","").replace("public final class ShieldEngine","final class ShieldEngine")
        idx=source.index("/** Offline")
        main="""class ShieldCheck {
          public static void main(String[] args) throws Exception {
            ShieldEngine e=new ShieldEngine(name -> new FileInputStream(new File(args[0],name)));
            for(int i=1;i<args.length;i++){
              ShieldEngine.Result r=e.analyze(args[i]);
              System.out.println(r.verdict+"|"+r.hamSpikes+"|"+r.spamSpikes);
              float[] x=e.features(args[i]);
              for(float f:x) System.out.print(f+" ");
              System.out.println();
            }
          }
        }
        """
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/"ShieldCheck.java";path.write_text(source[:idx]+main+source[idx:])
            proc=subprocess.run(["java",str(path),str(ASSETS),*MESSAGES],check=True,capture_output=True,text=True)
        lines=proc.stdout.splitlines()
        self.assertEqual(len(lines),2*len(MESSAGES))
        for i,m in enumerate(MESSAGES):
            p=self.model.analyze(m)
            self.assertEqual(lines[2*i],f"{p['verdict']}|{p['ham_spikes']}|{p['spam_spikes']}",m)
            np.testing.assert_allclose(np.fromstring(lines[2*i+1],sep=" "),self.model.features(m),rtol=1e-6,atol=1e-7)
if __name__=="__main__":unittest.main()
