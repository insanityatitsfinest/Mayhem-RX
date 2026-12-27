package com.rocketgod.mayhem.core.pager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.Base64;
import java.util.Arrays;
import java.util.regex.Pattern;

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
}
