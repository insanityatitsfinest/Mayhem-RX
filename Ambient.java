package com.rocketgod.mayhem.core.pager;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ambient datacast. Temperature scale and provisional icons from
 * https://emergencyradio.org/blog/decoding-the-ghost-weather-network/
 * Keep unknown fields unknown. Never attach the phone's calendar date to a record. */
public final class Ambient {
    private static final Pattern TAG = Pattern.compile("\\s*\\[\\d{1,4}\\]$");
    private static final Pattern SHORT = Pattern.compile("~&=.[!-']|~\\+=.[!-']");
    private static final Pattern LONG = Pattern.compile("~G1..[!-'].");
    private static final Pattern LABEL = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_ .,'/-]{0,31}");
    private static final Pattern CODE = Pattern.compile("[A-Z0-9]{2,4}");
    private static final String[] DAYS = {"Mon","Tue","Wed","Thu","Fri","Sat","Sun"};

    private static String sky(char c) {
        switch(c) {
            case '!': return "clear";
            case '"': return "partly cloudy";
            case '#': return "rain likely";
            case '$': return "overcast or fog";
            case '&': return "possible showers";
            case 39: return "rain";
            default: return "icon " + c + " unknown";
        }
    }

    public static String decode(String raw) {
        if (raw.length()<22 || raw.length()>4096 || raw.indexOf('~')<0) return null;
        String cleaned=raw.replace('’',(char)39).replace('‘',(char)39).replace('“','"').replace('”','"');
        int prefix=cleaned.indexOf('~');
        String s=TAG.matcher(cleaned.substring(prefix).trim()).replaceFirst("").trim();
        if(s.startsWith("~J") && s.length()==212) {
            StringBuilder result=new StringBuilder("Ambient weather · phrase table (locations unknown)");
            for(int i=4;i<212;i+=26) {
                String phrase=s.substring(i,i+25).trim();
                if(!phrase.matches("[ -~]+") || !phrase.matches(".*[A-Za-z]{2,}.*")) return null;
                result.append("\n").append(1+(i-4)/26).append(". ").append(phrase);
            }
            return result.toString();
        }
        if(s.endsWith(" .")) s=s.substring(0,s.length()-2).trim();
        if (s.indexOf('~',1)>=0 && !s.startsWith("~'=")) {
            StringBuilder reports=new StringBuilder();
            String[] records=s.split("(?=~(?:&=|G1|'=))");
            if (records.length<2 || records.length>32) return null;
            for (String record:records) {
                String report=decode(record);
                if (report==null) return null;
                if (reports.length()>0) reports.append("\n\n");
                reports.append(report);
            }
            return reports.toString();
        }
        // Bundles have a six-character prefix and fixed-width station blocks.
        // Do not assign calendar days from an unverified bundle header.
        if (s.startsWith("~<!") && s.length()>=46 && (s.length()-6)%20==0 && s.length()<=646) {
            StringBuilder out=new StringBuilder("Weather bundle · provisional · days in transmission order");
            for(int i=6;i<s.length();i+=20) {
                String block=s.substring(i,i+20);
                if(!block.substring(17).matches("[A-Z]{3}") || !block.substring(12,17).matches("[!-P]{5}")) return null;
                String report=forecast(block,0,block.substring(17),-1,false,false);
                if(report==null) return null;
                out.append("\n\n").append(report);
            }
            return out.toString();
        }
        String label;
        boolean extended=s.startsWith("~G1");
        boolean combo=s.startsWith("~'=");
        int start=0;
        if (combo) {
            start=s.indexOf("~+=",5);
            if(start<7 || start>9 || !s.substring(2,5).equals(s.substring(start+2,Math.min(s.length(),start+5)))) return null;
            label=s.substring(5,start);
            if(!CODE.matcher(label).matches()) return null;
        } else label="";
        Matcher m=(extended?LONG:SHORT).matcher(s).region(start,s.length());
        if(!m.lookingAt()) return null;
        int off=extended ? m.end()-2 : m.end();
        if(s.length()<off+17) return null;
        if(!combo) {
            label=s.substring(off+17).trim();
            if (label.endsWith(".")) label=label.substring(0,label.length()-1).trim();
            if(label.isEmpty() && !extended && off==5) label="Station unknown";
            if(!LABEL.matcher(label).matches()) return null;
        }
        int day=s.charAt(start+(extended?5:4))-'!';
        return forecast(s,off,label,day,extended,combo);
    }

    private static String forecast(String s,int off,String label,int day,boolean extended,boolean combo) {
        String flags=s.substring(off+12,off+17);
        for(int i=0;i<5;i++) if(flags.charAt(i)<'!' || flags.charAt(i)>'P') return null;
        StringBuilder body=new StringBuilder("Ambient weather · ").append(label);
        if(!extended) {
            char coarse=s.charAt(off), fine=s.charAt(off+1);
            int now=3*coarse-196+fine-'@';
            if(fine>='@' && fine<='B' && now>=-85 && now<=140)
                body.append(" · ").append(now).append("°F");
            else body.append(" · current unknown");
        }
        body.append("\nHigh / low °F · estimated");
        int valid=0;
        for(int i=0;i<5;i++) {
            int pos=off+2+i*2;
            int hi=2*s.charAt(pos)-129, lo=2*s.charAt(pos+1)-132;
            body.append('\n').append(day<0 ? "Day "+(i+1) : DAYS[(day+i)%7]).append("  ");
            if(lo < -85 || hi > 140 || hi<lo || hi-lo>75 || s.charAt(pos)=='?' || s.charAt(pos+1)=='?')
                body.append("unknown");
            else { valid++; body.append(hi).append(" / ").append(lo); }
            body.append(" · ").append(sky(flags.charAt(i)));
        }
        if(valid<4) return null;
        if(combo) body.append("\nExtra fields unparsed");
        return body.toString();
    }
}
