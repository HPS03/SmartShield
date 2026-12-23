"""Export the trusted original checkpoint and fitted sklearn objects for the JVM.
The storage layout is pinned to this repository's original checkpoint SHA.
No PyTorch pickle is executed. Only load the repository's trusted joblib files.
"""
import hashlib
import struct
import zipfile
from pathlib import Path
import joblib
import numpy as np
from sklearn.feature_extraction.text import ENGLISH_STOP_WORDS

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'MyApplication/app/src/main/assets'
# NLTK English stopwords used by the notebook (including contraction fragments).
CLEAN_STOP_WORDS = set("""i me my myself we our ours ourselves you you're you've you'll you'd your yours yourself yourselves he him his himself she she's her hers herself it it's its itself they them their theirs themselves what which who whom this that that'll these those am is are was were be been being have has had having do does did doing a an the and but if or because as until while of at by for with about against between into through during before after above below to from up down in out on off over under again further then once here there when where why how all any both each few more most other some such no nor not only own same so than too very s t can will just don don't should should've now d ll m o re ve y ain aren aren't couldn couldn't didn didn't doesn doesn't hadn hadn't hasn hasn't haven haven't isn isn't ma mightn mightn't mustn mustn't needn needn't shan shan't shouldn shouldn't wasn wasn't weren weren't won won't wouldn wouldn't""".split())

def main():
    checkpoint = ROOT / 'snn_spam_model.pth'
    if hashlib.sha256(checkpoint.read_bytes()).hexdigest() != '78c4396fdd8cbcd93a6cbf39266427bb7e29b78083e84f887e2d59ea38eea305':
        raise ValueError('Unexpected checkpoint; verify tensor layout before exporting')
    vectorizer = joblib.load(ROOT / 'vectorizer.pkl')
    scaler = joblib.load(ROOT / 'scaler.pkl')
    assert len(vectorizer.vocabulary_) == 900 and scaler.n_features_in_ == 917
    assert vectorizer.ngram_range == (1, 3) and vectorizer.sublinear_tf and vectorizer.norm == 'l2'
    ASSETS.mkdir(parents=True, exist_ok=True)
    terms = sorted(vectorizer.vocabulary_, key=vectorizer.vocabulary_.get)
    (ASSETS / 'terms.txt').write_text('\n'.join(terms)+'\n', encoding='utf8')
    (ASSETS / 'clean_stopwords.txt').write_text('\n'.join(sorted(CLEAN_STOP_WORDS))+'\n', encoding='utf8')
    (ASSETS / 'tfidf_stopwords.txt').write_text('\n'.join(sorted(ENGLISH_STOP_WORDS))+'\n', encoding='utf8')
    with zipfile.ZipFile(checkpoint) as z, (ASSETS / 'snn.bin').open('wb') as out:
        out.write(b'SSN1')
        for a in (vectorizer.idf_, scaler.scale_, scaler.min_):
            out.write(np.asarray(a, dtype='>f8').tobytes())
        for idx, count in [(0,128*917),(1,128),(6,2*128),(7,2)]:
            w = np.frombuffer(z.read(f'snn_spam_model/data/{idx}'), dtype='<f4')
            assert w.size == count and np.isfinite(w).all()
            out.write(w.astype('>f4').tobytes())
        for idx, expected in [(2,1),(3,1),(5,0.9),(8,1),(9,1),(11,0.9)]:
            assert np.isclose(np.frombuffer(z.read(f'snn_spam_model/data/{idx}'), dtype='<f4')[0],expected)
    print('Exported 917-feature portable model')

if __name__ == '__main__':
    main()
