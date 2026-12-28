package com.rocketgod.mayhem.core.pager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Arrays;
import java.util.regex.Pattern;
import javax.crypto.AEADBadTagException;
import javax.crypto.IllegalBlockSizeException;

/** Local, bounded conversions. Never substitute a candidate for the original page. */
public final class PagerPayload {
    private static final Pattern WORD = Pattern.compile("[01][0-9A-Fa-f]{5}");
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            if (s.length()>0) s.append(' ');
            s.append(HEX[(x&255)>>>4]).append(HEX[x&15]);
        }
        return s.toString();
    }
    private static String text(byte[] bytes) {
        Charset cs = StandardCharsets.UTF_8;
        if (bytes.length>=2 && ((bytes[0]==-1 && bytes[1]==-2) || (bytes[0]==-2 && bytes[1]==-1)))
            cs = StandardCharsets.UTF_16;
        try {
            String s = cs.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            if (s.trim().isEmpty()) return null;
            for (int i=0;i<s.length();i++) {
                char c=s.charAt(i);
                if ((Character.isISOControl(c) && "\t\n\r".indexOf(c)<0) || Character.getType(c)==Character.FORMAT || c==0xfffd) return null;
            }
            return s;
        } catch (CharacterCodingException ex) { return null; }
    }
    private static final Pattern SEQUENCE = Pattern.compile("\\s+\\[\\d{1,4}\\]$");
    private static final Pattern LOG = Pattern.compile("^(?:FLEX |RIC ).{0,160}? (?:ALPHA|BIN)(?: PARTIAL)?: ");
    private static String sections(byte[] data) {
        StringBuilder found=new StringBuilder();
        for(int i=0;i<data.length && found.length()<2048;) {
            int start=i;
            while(i<data.length && data[i]>=32 && data[i]<=126) i++;
            if(i-start>=10) {
                String run=new String(data,start,i-start,StandardCharsets.US_ASCII).trim();
                if(run.length()>=10 && run.indexOf(' ')>0 && PagerText.readable(run,false) &&
                        run.matches(".*[a-zA-Z]{3,} [a-zA-Z0-9]{2,}.*"))
                    found.append("\nOffset ").append(start).append(" · ").append(run);
            }
            i++;
        }
        return found.toString();
    }
    private static String flex(String[] parts) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ByteArrayOutputStream seven = new ByteArrayOutputStream();
        int bits=0, n=0;
        for (String part:parts) {
            if (!WORD.matcher(part).matches()) return "Incomplete or invalid FLEX words. Missing bits cannot be inferred.";
            int w=Integer.parseInt(part,16);
            for (int i=0;i<21;i+=7) seven.write((w>>>i)&127);
            bits |= w<<n;
            n+=21;
            while(n>=8) { bytes.write(bits); bits>>>=8; n-=8; }
        }
        StringBuilder result=new StringBuilder("FLEX · "+parts.length+" × 21 bits · low bit first");
        boolean found=false;
        for (int width:new int[]{8,7}) {
            byte[] raw=(width==8?bytes:seven).toByteArray();
            int end=raw.length;
            while(end>0 && raw[end-1]==0) end--;
            String candidate=text(Arrays.copyOf(raw,end));
            String weather=candidate==null?null:Ambient.decode(candidate);
            if(weather!=null) {
                result.append("\n\n").append(weather);
                found=true;
            } else if(candidate!=null && candidate.length()>=3 && PagerText.readable(candidate,false)) {
                result.append("\n\n").append(width).append("-bit text candidate\n").append(candidate);
                found=true;
            }
        }
        if(!found) {
            String runs=sections(bytes.toByteArray());
            if(!runs.isEmpty()) result.append("\nPossible embedded text").append(runs);
            else result.append("\nUnknown payload · No readable text recognized.");
        }
        result.append("\n\nPacked bytes · ").append(bytes.size()).append("\n").append(hex(bytes.toByteArray()));
        if(n>0) result.append("\nRemaining bits · ").append(n).append(" (value ").append(bits).append(")");
        return result.toString();
    }
    private static byte[] ascii85(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i=0;
        while(i<s.length()) {
            if(s.charAt(i)=='z') { for(int j=0;j<4;j++) out.write(0); i++; continue; }
            int count=Math.min(5,s.length()-i);
            if(count==1) return null;
            long v=0;
            for(int j=0;j<5;j++){
                int c=j<count?s.charAt(i++)-33:84;
                if(c<0 || c>84) return null;
                v=v*85+c;
            }
            if(v>0xffffffffL) return null;
            for(int j=0;j<count-1;j++) out.write((int)(v>>>(24-8*j)));
        }
        return out.toByteArray();
    }
    public static String report(String format,byte[] bytes) {
        if(bytes.length>=2) {
            int a=bytes[0]&255,b=bytes[1]&255;
            boolean gzip=a==31 && b==139;
            boolean zlib=a==120 && (256*a+b)%31==0;
            if(gzip || zlib) {
                java.io.InputStream raw=new java.io.ByteArrayInputStream(bytes);
                try(java.io.InputStream in=gzip?new java.util.zip.GZIPInputStream(raw):new java.util.zip.InflaterInputStream(raw)) {
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    byte[] buf=new byte[2048];
                    int n;
                    while((n=in.read(buf))!=-1) {
                        if(out.size()+n>65536) return "Expansion exceeds 64 KiB · stopped";
                        out.write(buf,0,n);
                    }
                    String t=text(out.toByteArray());
                    if(t!=null) return format+" · "+(gzip?"gzip":"zlib")+" · "+out.size()+" bytes\n"+t+"\n\nBytes\n"+hex(bytes);
                } catch(java.io.IOException ignored) { /* preserve unrecognized input */ }
            }
            if(bytes.length>=4 && a==80 && b==75 && bytes[2]==3 && bytes[3]==4) format+=" · ZIP signature";
            if(bytes.length>=4 && a==137 && b==80 && bytes[2]==78 && bytes[3]==71) format+=" · PNG signature";
            if(bytes.length>=4 && a==37 && b==80 && bytes[2]==68 && bytes[3]==70) format+=" · PDF signature";
        }
        String s=text(bytes);
        if(s!=null) {
            String weather=Ambient.decode(s);
            if(weather!=null) return weather;
        }
        return format+" · "+bytes.length+" bytes\n"+(s==null?"No readable Unicode text.":s)
            +"\n\nBytes\n"+hex(bytes);
    }
    public static String inlineText(String input) {
        if (input.length()>4096 || input.length()<4) return null;
        String s=SEQUENCE.matcher(input.trim()).replaceFirst("");
        if (!(s.startsWith("<~") || s.matches("[0-9A-Fa-f ]{6,}") ||
              s.matches("[A-Za-z0-9+/_-]{6,}={0,2}"))) return null;
        String result=inspect(s,false);
        if (result.startsWith("Ambient weather")) return result;
        int end=result.indexOf("\n\nBytes");
        if(end<0 || result.contains("No readable Unicode")) return null;
        String value=result.substring(result.indexOf('\n')+1,end);
        return value.length()>=3 && PagerText.readable(value,false) ? result : null;
    }
    public static String logLine(String line) {
        java.util.regex.Matcher m=LOG.matcher(line);
        if(!m.find()) return line;
        String data=line.substring(m.end());
        String weather=Ambient.decode(data);
        if(weather!=null) return m.group()+"\n"+weather;
        if(m.group().contains(" PARTIAL")) return line;
        boolean binary=m.group().contains(" BIN:");
        String conversion=binary?inspect(data,true):inlineText(data);
        if(conversion==null || conversion.contains("Unknown payload")) return line;
        return m.group()+"\n"+conversion.split("\n\n(?:Packed bytes|Bytes)",2)[0];
    }
    public static String inspect(String input, boolean binary) {
        if(input.length()>4096) return "Limit is 4096 characters.";
        String s=input.trim().replace("\r\n","\n");
        int marker=s.lastIndexOf("\n\nOriginal\n");
        if(marker>=0) s=s.substring(marker+11).trim();
        if(s.startsWith("FLEX ") && (s.contains(" BIN: ") || s.contains(" BIN PARTIAL: "))) binary=true;
        s=LOG.matcher(s).replaceFirst("");
        s=SEQUENCE.matcher(s).replaceFirst("").trim();
        String weather=binary?null:Ambient.decode(s);
        if(weather!=null) return weather;
        if(s.isEmpty()) return "Paste encoded text or FLEX words.";
        String[] parts=s.split("\\s+");
        if(binary || (parts.length>1 && (WORD.matcher(parts[0]).matches() || parts[0].equals("??????")) &&
            Arrays.stream(parts).allMatch(p -> WORD.matcher(p).matches() || p.equals("??????")))) return flex(parts);
        String compact=String.join("",parts);
        if(compact.matches("[01]{8,}") && compact.length()%8==0) {
            byte[] data=new byte[compact.length()/8];
            for(int i=0;i<data.length;i++) data[i]=(byte)Integer.parseInt(compact.substring(i*8,i*8+8),2);
            return report("Binary digits",data);
        }
        if(compact.matches("[a-fA-F0-9]+") && compact.length()%2==0) {
            byte[] data=new byte[compact.length()/2];
            for(int i=0;i<data.length;i++) data[i]=(byte)Integer.parseInt(compact.substring(i*2,i*2+2),16);
            return report("Hex",data);
        }
        if(compact.length()>=4 && compact.matches("[A-Za-z0-9+/_-]+={0,2}")) {
            String b=compact.replace('-','+').replace('_','/');
            try {
                byte[] data=Base64.getDecoder().decode(b);
                String canonical=Base64.getEncoder().encodeToString(data);
                if(b.equals(canonical) || b.equals(canonical.replace("=",""))) return report("Base64 candidate",data);
            } catch(IllegalArgumentException ignored) {}
        }
        boolean marked=compact.startsWith("<~") && compact.endsWith("~>");
        if(marked || (parts.length==1 && compact.length()>=5)) {
            byte[] data=ascii85(marked?compact.substring(2,compact.length()-2):compact);
            if(data!=null && data.length>0 && (marked || text(data)!=null))
                return report("Ascii85 candidate",data);
            if(data!=null) return "Unknown format · "+s.length()+" characters\nAscii85 conversion produced no readable text.";
        }
        return "Unknown format · "+s.length()+" characters\nNo supported text encoding identified.";
    }
    private static boolean prefix(byte[] b,int... sig) {
        if(b.length<sig.length)return false;
        for(int i=0;i<sig.length;i++)if((b[i]&255)!=sig[i])return false;
        return true;
    }
    // MC68175 A-12: end fill is opposite the last data bit. If there
    // is no fill, the final mixed unit must still be kept in full.
    public static int flexBits(int count,int last,int width,boolean more) {
        if(count<1 || count>4096 || last<0 || last>0x1fffff || width<1 || width>16)return -1;
        int total=count*21;
        int tail=Integer.numberOfLeadingZeros((last>>>20)==0?last:last^0x1fffff)-11;
        int n=more ? total/width*width : (total-tail+width-1)/width*width;
        if(n<=0 || n>total || (more && total-n>0 && tail!=total-n))return -1;
        return n;
    }

    public static String detect(String raw) {
        String[] a=raw.trim().split("\\s+");
        String s=String.join("",a);
        if(s.isEmpty())return "";
        if(s.matches("[a-fA-F0-9]+")) {
            if(Arrays.stream(a).allMatch(t->WORD.matcher(t).matches()))return a.length>=4?"FLEX":"Choose Hex or FLEX for short six-digit groups.";
            return s.length()%2==0?"Hex":"Odd number of hex digits. Check for missing input.";
        }
        if(s.matches("[A-Za-z0-9+/]+={0,2}") && s.length()>=8 && s.length()%4!=1)return "Base64";
        return "Choose the input format manually.";
    }
    private static byte[] labBytes(String raw,String mode) {
        String compact=raw.replaceAll("\\s+","");
        if(compact.isEmpty()||compact.length()>16384)throw new IllegalArgumentException("Enter up to 16384 characters.");
        if(mode.equals("Base64")) {
            try { return Base64.getDecoder().decode(compact); }
            catch(IllegalArgumentException ex){throw new IllegalArgumentException("Invalid input for Base64");}
        }
        if(mode.equals("FLEX")) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            String[] words=raw.trim().split("\\s+");
            int acc=0,n=0,last=0;
            for(String word:words) {
                if(!WORD.matcher(word).matches())throw new IllegalArgumentException("Use six-digit FLEX words without headers.");
                last=Integer.parseInt(word,16);
                acc|=last<<n;n+=21;
                while(n>=8){out.write(acc&255);acc>>>=8;n-=8;}
            }
            int bits=flexBits(words.length,last,8,false);
            if(bits<=0||bits%8!=0)throw new IllegalArgumentException("No byte boundary. Use a complete 8-bit FLEX message.");
            return Arrays.copyOf(out.toByteArray(),bits/8);
        }
        if(!compact.matches("(?:[a-fA-F0-9]{2})+"))throw new IllegalArgumentException("Use pairs of hex digits.");
        byte[] b=new byte[compact.length()/2];
        for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(compact.substring(2*i,2*i+2),16);
        return b;
    }
    private static byte[] cipherBytes(String value,boolean required) {
        String s=value==null?"":value.trim();
        if(s.isEmpty()) {
            if(required)throw new IllegalArgumentException("Enter a key in hex or Base64.");
            return new byte[0];
        }
        boolean base64=s.regionMatches(true,0,"b64:",0,4)||s.regionMatches(true,0,"base64:",0,7);
        if(base64) s=s.substring(s.indexOf(':')+1).trim();
        if(base64&&s.isEmpty()) {
            if(required)throw new IllegalArgumentException("Enter a key in hex or Base64.");
            return new byte[0];
        }
        if(!base64) {
            String h=s.replaceAll("[\\s:,]","");
            if(h.matches("[0-9A-Fa-f]+")) {
                if(h.length()%2!=0)throw new IllegalArgumentException("Hex key or IV needs an even number of digits.");
                byte[] out=new byte[h.length()/2];
                for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(h.substring(2*i,2*i+2),16);
                return out;
            }
        }
        try {
            String b=s.replaceAll("\\s+","").replace('-','+').replace('_','/');
            return Base64.getDecoder().decode(b);
        } catch(IllegalArgumentException ex){throw new IllegalArgumentException("Key and IV must be hex or Base64.");}
    }
    public static String labInput(String raw,String mode,String charset) {
        if(mode.equals("Detect")) {
            mode=detect(raw);
            if(!mode.equals("Hex") && !mode.equals("FLEX") && !mode.equals("Base64"))return mode;
            return "Detected "+mode+" · check input mode if unexpected\n"+labInput(raw,mode,charset);
        }
        if(mode.equals("POCSAG"))return PagerText.numericReview(raw);
        try { return lab(labBytes(raw,mode),charset); }
        catch(IllegalArgumentException ex){return ex.getMessage();}
    }
    public static String labDecrypt(String raw,String mode,String charset,String algorithm,String keyText,String ivText) {
        if(mode.equals("POCSAG"))return "POCSAG mode has no byte payload to decrypt.";
        String inputMode=mode;
        if(inputMode.equals("Detect")) {
            inputMode=detect(raw);
            if(!inputMode.equals("Hex") && !inputMode.equals("FLEX") && !inputMode.equals("Base64"))
                return inputMode.isEmpty()?"Paste ciphertext first.":inputMode;
        }
        try {
            byte[] key=cipherBytes(keyText,true);
            byte[] iv=cipherBytes(ivText,false);
            byte[] data=labBytes(raw,inputMode);
            PagerCipher.Result result=PagerCipher.decrypt(data,algorithm,key,iv);
            return lab(result.bytes,charset,"Decrypted · "+result.note+"\n");
        } catch(AEADBadTagException ex) {
            return "GCM tag check failed. Check key, IV/nonce and input.";
        } catch(GeneralSecurityException ex) {
            if(ex instanceof NoSuchAlgorithmException)return "Cipher mode is not available on this device.";
            if(ex instanceof InvalidKeyException)return "Invalid key for this cipher mode.";
            if(ex instanceof InvalidAlgorithmParameterException)return "Invalid IV/nonce for this cipher mode.";
            if(ex instanceof IllegalBlockSizeException)return "Ciphertext length does not fit this cipher mode.";
            return "Decrypt failed. Check key, IV/nonce, mode and input.";
        } catch(IllegalArgumentException ex) {
            String message=ex.getMessage();
            return message==null||message.isEmpty()?"Check key, IV/nonce, mode and input.":message;
        }
    }
    public static String lab(byte[] original,String charset) { return lab(original,charset,""); }
    private static String lab(byte[] original,String charset,String prefix) {
        if(original.length==0)return "Empty payload";
        byte[] b=original;
        String kind=prefix(b,31,139)?"gzip":prefix(b,80,75,3,4)?"ZIP":
            b.length>=2 && (b[0]&15)==8 && (b[0]&255)<=120 && ((b[0]&255)*256+(b[1]&255))%31==0?"zlib":"";
        String note="";
        if(!kind.isEmpty()) {
            java.io.InputStream raw=new java.io.ByteArrayInputStream(b);
            try(java.io.InputStream in=kind.equals("gzip")?new java.util.zip.GZIPInputStream(raw):
                kind.equals("ZIP")?new java.util.zip.ZipInputStream(raw):new java.util.zip.InflaterInputStream(raw)){
                if(in instanceof java.util.zip.ZipInputStream){
                    java.util.zip.ZipEntry entry=((java.util.zip.ZipInputStream)in).getNextEntry();
                    if(entry==null||entry.isDirectory())throw new java.io.IOException();
                }
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                byte[] buf=new byte[2048];int n;
                while((n=in.read(buf))!=-1){
                    if(out.size()+n>65536)return "Expansion exceeds 64 KiB · stopped";
                    out.write(buf,0,n);
                }
                b=out.toByteArray();
                note=kind+(kind.equals("ZIP")?" first entry":"")+" expanded · "+b.length+" bytes\n";
            }catch(Exception ex){note=kind+" candidate · expansion unavailable\n";}
        }
        String sig=prefix(b,137,80,78,71,13,10,26,10)?"PNG":prefix(b,37,80,68,70,45)?"PDF":
            prefix(b,255,216,255)?"JPEG":prefix(b,71,73,70,56)?"GIF":prefix(b,82,73,70,70)?"RIFF":
            prefix(b,66,90,104)?"bzip2":prefix(b,253,55,122,88,90,0)?"XZ":"";
        String t=text(b);
        int score=0;
        if(!sig.isEmpty())score=2;
        else if(t!=null && PagerText.readable(t,false))score=1;
        StringBuilder s=new StringBuilder(prefix).append(original.length+" input bytes\n"+note);
        s.append(score==2?"2/2 · "+sig+" signature only":score==1?"1/2 · plausible Unicode":"0/2 · opaque data · format unknown");
        if(!charset.equals("Auto")){
            try{t=Charset.forName(charset).newDecoder().decode(ByteBuffer.wrap(b)).toString();}
            catch(Exception ex){t=null;}
            s.append("\nManual ").append(charset).append(" · unverified");
        } else if(score!=1)t=null;
        if(t!=null)s.append("\n").append(t.substring(0,Math.min(t.length(),2048)).replaceAll("[\\p{Cf}\\p{Cc}&&[^\\n\\t]]","·"));
        s.append("\n\nOffset   Hex bytes                 ASCII\n");
        for(int i=0;i<Math.min(b.length,512);i+=8){
            s.append(String.format(java.util.Locale.ROOT,"%04X     ",i));
            for(int j=i;j<i+8;j++)if(j<b.length)s.append(HEX[b[j]>>>4&15]).append(HEX[b[j]&15]).append(' ');else s.append("   ");
            s.append("  ");
            for(int j=i;j<Math.min(i+8,b.length);j++)s.append(b[j]>=32 && b[j]<127?(char)b[j]:'.');
            s.append('\n');
        }
        if(b.length>512)s.append("Showing first 512 bytes\n");
        if(b.length>=2)s.append("First 16 bits · unsigned LE ").append((b[0]&255)+256*(b[1]&255))
            .append(" · BE ").append((b[1]&255)+256*(b[0]&255));
        return s.toString();
    }
}
