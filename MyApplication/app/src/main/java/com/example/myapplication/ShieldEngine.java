package com.example.myapplication;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Offline, dependency-free inference using the original dense SNN weights. */
public final class ShieldEngine {
    public static final int INPUT = 917, TERMS = 900, HIDDEN = 128, STEPS = 50;
    private final Map<String,Integer> vocab = new HashMap<>();
    private final Set<String> cleanStop, tfidfStop;
    private final double[] idf, scale, offset;
    private final float[] w1, b1, w2, b2;
    private static final String[] KEYWORDS = {"otp","verify","bank","account","urgent","click","lottery","reward","winner","prize"};
    private static final Pattern LINK = Pattern.compile("(?i)(https?://|www\\.)\\S+");
    private static final Pattern TOKEN = Pattern.compile("[a-z0-9]{2,}");
    public interface Assets { InputStream open(String name) throws IOException; }
    public ShieldEngine(Assets assets) throws IOException {
        List<String> terms = lines(assets, "terms.txt");
        if (terms.size()!=TERMS || new HashSet<>(terms).size()!=TERMS) throw new IOException("Invalid vocabulary");
        for (int i=0;i<TERMS;i++) vocab.put(terms.get(i),i);
        cleanStop = new HashSet<>(lines(assets,"clean_stopwords.txt"));
        tfidfStop = new HashSet<>(lines(assets,"tfidf_stopwords.txt"));
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(assets.open("snn.bin")))) {
            if (in.readInt()!=0x53534e31) throw new IOException("Invalid model header");
            idf = doubles(in,TERMS); scale = doubles(in,INPUT); offset = doubles(in,INPUT);
            w1 = floats(in,HIDDEN*INPUT); b1 = floats(in,HIDDEN);
            w2 = floats(in,2*HIDDEN); b2 = floats(in,2);
            if(in.read()!=-1) throw new IOException("Unexpected model bytes");
        }
    }
    private static List<String> lines(Assets assets,String name) throws IOException {
        List<String> out = new ArrayList<>();
        try(BufferedReader r=new BufferedReader(new InputStreamReader(assets.open(name), StandardCharsets.UTF_8))) {
            String s; while((s=r.readLine())!=null) out.add(s);
        } return out;
    }
    private static double[] doubles(DataInputStream in,int n)throws IOException{
        double[] a=new double[n];for(int i=0;i<n;i++){a[i]=in.readDouble();if(!Double.isFinite(a[i]))throw new IOException("Invalid feature parameter");}return a;
    }
    private static float[] floats(DataInputStream in,int n)throws IOException{
        float[] a=new float[n];for(int i=0;i<n;i++){a[i]=in.readFloat();if(!Float.isFinite(a[i]))throw new IOException("Invalid weight");}return a;
    }
    private static boolean containsAny(String text,String... patterns){for(String p:patterns)if(text.contains(p))return true;return false;}
    public float[] features(String raw){
        String lower=raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]","");
        List<String> words=new ArrayList<>();
        for(String s:lower.trim().split("\\s+"))if(!s.isEmpty()&&!cleanStop.contains(s))words.add(s);
        String clean=String.join(" ",words);
        List<String> tokens=new ArrayList<>();Matcher matcher=TOKEN.matcher(clean);
        while(matcher.find())if(!tfidfStop.contains(matcher.group()))tokens.add(matcher.group());
        double[] x=new double[INPUT];
        for(int i=0;i<tokens.size();i++){
            String term="";
            for(int n=0;n<3&&i+n<tokens.size();n++){
                term+=(n==0?"":" ")+tokens.get(i+n);
                Integer k=vocab.get(term);if(k!=null)x[k]++;
            }
        }
        double norm=0;for(int i=0;i<TERMS;i++){if(x[i]>0)x[i]=(1+Math.log(x[i]))*idf[i];norm+=x[i]*x[i];}
        if(norm>0){norm=Math.sqrt(norm);for(int i=0;i<TERMS;i++)x[i]/=norm;}
        int j=TERMS;
        x[j++]=containsAny(clean,"http","www")?1:0;
        x[j++]=containsAny(clean,".xyz",".top",".click",".gq",".work")?1:0;
        x[j++]=containsAny(clean,"bit.ly","tinyurl","t.co","goo.gl")?1:0;
        for(String k:KEYWORDS)x[j++]=clean.contains(k)?1:0;
        x[j++]=clean.length()/200.0;
        int digits=0,upper=0;for(char c:clean.toCharArray()){if(Character.isDigit(c))digits++;if(Character.isUpperCase(c))upper++;}
        x[j++]=digits/(double)Math.max(1,clean.length());x[j++]=upper/(double)Math.max(1,clean.length());x[j]=clean.contains("!")?1:0;
        float[] out=new float[INPUT];for(int i=0;i<INPUT;i++)out[i]=(float)(x[i]*scale[i]+offset[i]);
        return out;
    }
    public int[] spikes(float[] x){
        if(x.length!=INPUT)throw new IllegalArgumentException("Expected 917 features");
        int[] times=new int[INPUT];for(int i=0;i<INPUT;i++)times[i]=(int)(STEPS*(1f-x[i]));
        float[] m1=new float[HIDDEN],m2=new float[2];
        boolean[] s1=new boolean[HIDDEN];int[] count=new int[2];
        for(int t=0;t<STEPS;t++){
            for(int h=0;h<HIDDEN;h++){
                float current=b1[h];for(int i=0;i<INPUT;i++)if(times[i]==t)current+=w1[h*INPUT+i];
                m1[h]=0.9f*m1[h]+current-(m1[h]>1f?1f:0f);s1[h]=m1[h]>1f;
            }
            for(int k=0;k<2;k++){
                float current=b2[k];for(int h=0;h<HIDDEN;h++)if(s1[h])current+=w2[k*HIDDEN+h];
                m2[k]=0.9f*m2[k]+current-(m2[k]>1f?1f:0f);if(m2[k]>1f)count[k]++;
            }
        }return count;
    }
    public static final class Result {
        public final int hamSpikes,spamSpikes;public final String verdict; public final List<String> reasons;
        Result(int[] s,String v,List<String> r){hamSpikes=s[0];spamSpikes=s[1];verdict=v;reasons=Collections.unmodifiableList(r);}
    }
    public Result analyze(String raw){
        if(raw.trim().isEmpty()||raw.length()>5000)throw new IllegalArgumentException("Enter 1–5000 characters");
        int[] s=spikes(features(raw));String t=raw.toLowerCase(Locale.ROOT);List<String> reasons=new ArrayList<>();
        boolean request=containsAny(t,"share otp","send otp","update kyc","verify account","account blocked","pay now","claim reward","registration fee");
        boolean link=LINK.matcher(t).find();boolean suspicious=link&&containsAny(t,".xyz",".top",".click",".loan",".gq",".cf",".tk","bit.ly","tinyurl");
        if(s[1]>s[0])reasons.add("Model classified message as spam");
        if(request)reasons.add("Request for sensitive action or payment");
        if(link)reasons.add("Message contains a link");
        if(suspicious)reasons.add("Potentially suspicious link pattern");
        String verdict=(s[1]>s[0]||suspicious||request&&link)?"HIGH RISK":(request||link||s[0]==s[1])?"CAUTION":"LOWER RISK";
        if(reasons.isEmpty())reasons.add("No selected warning patterns; not proof of safety");
        return new Result(s,verdict,reasons);
    }
}
