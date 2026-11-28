package com.mentalfrostbyte.jello.util.client.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

   
                   
  
                                                             
        
                                                         
         
                                                                  
                        
  
               
       
                                                                    
                                                             
        
  
                                                     
                              
        
                                                                
         
                                                   
                                                           
   
public class YrcParser {

              
    public static class YrcLine implements Comparable<YrcLine> {
        public long startTime;                                  
        public String content;                        
        public List<YrcWord> words;              

        public YrcLine(long startTime, String content, List<YrcWord> words) {
            this.startTime = startTime;
            this.content = content;
            this.words = words;
        }

        @Override
        public int compareTo(YrcLine o) {
            return Long.compare(this.startTime, o.startTime);
        }
    }

                   
    public static class YrcWord {
        public long start;                 
        public long duration;              
        public String text;           

        public YrcWord(long start, long duration, String text) {
            this.start = start;
            this.duration = duration;
            this.text = text;
        }
    }

                                 
    private static final Pattern WORD_PATTERN =
            Pattern.compile("\\[(\\d+),(\\d+)]([^\\[]*)");

                                              
    private static final Pattern NETEASE_WORD_TS =
            Pattern.compile("\\((\\d+),(\\d+)(?:,\\d+)?\\)");

       
                     
      
                              
                                      
       
    public static List<YrcLine> parse(String yrcText) {
        if (yrcText == null || yrcText.trim().isEmpty()) {
            return new ArrayList<>();
        }

        List<YrcLine> lines = new ArrayList<>();
        String[] rawLines = yrcText.split("\n");

        for (String rawLine : rawLines) {
            if (rawLine == null || rawLine.trim().isEmpty()) continue;

                                                     
            List<YrcWord> words = NETEASE_WORD_TS.matcher(rawLine).find()
                    ? parseTimestampFirstWords(rawLine)
                    : parseWordPrefixWords(rawLine);

            if (!words.isEmpty()) {
                                                                
                                                     
                YrcWord first = words.get(0);
                String trimmedLeading = first.text.replaceFirst("^\\s+", "");
                if (!trimmedLeading.isEmpty()) {
                    first.text = trimmedLeading;
                }

                StringBuilder contentBuilder = new StringBuilder();
                for (YrcWord word : words) {
                    contentBuilder.append(word.text);
                }
                String content = contentBuilder.toString().trim();
                if (!content.isEmpty()) {
                    lines.add(new YrcLine(words.get(0).start, content, words));
                }
            }
        }

        Collections.sort(lines);
        return lines;
    }

       
                                                                  
                                   
       
    private static List<YrcWord> parseTimestampFirstWords(String rawLine) {
                             
        String body = rawLine;
        Matcher header = QRC_LINE_HEADER_PATTERN.matcher(body);
        if (header.find()) {
            body = body.substring(header.end());
        }

        List<YrcWord> words = new ArrayList<>();
        Matcher matcher = NETEASE_WORD_TS.matcher(body);
        long pendingStart = -1L;
        long pendingDuration = 0L;
        int textStart = 0;

        while (matcher.find()) {
            if (pendingStart >= 0L) {
                String word = body.substring(textStart, matcher.start());
                if (!word.isEmpty()) {
                    words.add(new YrcWord(pendingStart, pendingDuration, word));
                }
            }
            pendingStart = Long.parseLong(matcher.group(1));
            pendingDuration = Long.parseLong(matcher.group(2));
            textStart = matcher.end();
        }

        if (pendingStart >= 0L) {
            String word = body.substring(textStart);
            if (!word.isEmpty()) {
                words.add(new YrcWord(pendingStart, pendingDuration, word));
            }
        }
        return words;
    }

                                                    
    private static List<YrcWord> parseWordPrefixWords(String rawLine) {
        List<YrcWord> words = new ArrayList<>();
        Matcher matcher = WORD_PATTERN.matcher(rawLine);
        while (matcher.find()) {
            long start = Long.parseLong(matcher.group(1));
            long duration = Long.parseLong(matcher.group(2));
            String word = matcher.group(3);

            if (word == null || word.isEmpty()) continue;

            words.add(new YrcWord(start, duration, word));
        }
        return words;
    }

       
                                
                                                                
       
    public static boolean isYrc(String text) {
        if (text == null || text.isEmpty()) return false;
                                                               
        return WORD_PATTERN.matcher(text).find()
                || NETEASE_WORD_TS.matcher(text).find();
    }

                                                             

                                                         
    private static final Pattern QRC_WORD_PATTERN =
            Pattern.compile("(.*?)\\((\\d+),(\\d+)\\)");
                                   
    private static final Pattern QRC_LINE_HEADER_PATTERN =
            Pattern.compile("^\\[(\\d+),(\\d+)\\]");
                                                         
    private static final Pattern QRC_META_PATTERN =
            Pattern.compile("^\\[[a-zA-Z]+:");

       
                         
      
                                                                        
                                                        
                                                                       
                                 
      
                                            
                                      
       
    public static List<YrcLine> parseQrc(String qrcText) {
        if (qrcText == null || qrcText.trim().isEmpty()) {
            return new ArrayList<>();
        }

        String body = extractQrcLyricContent(qrcText);
        List<YrcLine> lines = new ArrayList<>();
        String[] rawLines = body.split("\n");

        for (String rawLine : rawLines) {
            if (rawLine == null || rawLine.trim().isEmpty()) continue;

            String line = rawLine.trim();
                                             
            if (QRC_META_PATTERN.matcher(line).find()) continue;

                                        
            long headerStart = -1;
            Matcher header = QRC_LINE_HEADER_PATTERN.matcher(line);
            if (header.find()) {
                headerStart = Long.parseLong(header.group(1));
                line = line.substring(header.end());
            }

            List<YrcWord> words = new ArrayList<>();
            StringBuilder contentBuilder = new StringBuilder();
            long lineStart = -1;

            Matcher matcher = QRC_WORD_PATTERN.matcher(line);
            while (matcher.find()) {
                String word = matcher.group(1);
                long start = Long.parseLong(matcher.group(2));
                long duration = Long.parseLong(matcher.group(3));

                if (word == null || word.isEmpty()) continue;

                if (lineStart < 0) lineStart = start;
                words.add(new YrcWord(start, duration, word));
                contentBuilder.append(word);
            }

            if (!words.isEmpty()) {
                String content = contentBuilder.toString().trim();
                if (!content.isEmpty()) {
                    if (lineStart < 0) lineStart = headerStart >= 0 ? headerStart : 0;
                    lines.add(new YrcLine(lineStart, content, words));
                }
            }
        }

        Collections.sort(lines);
        return lines;
    }

       
                        
                                         
       
    public static boolean isQrc(String text) {
        if (text == null || text.isEmpty()) return false;
        return QRC_WORD_PATTERN.matcher(extractQrcLyricContent(text)).find();
    }

       
                                     
                                                                                          
                                                
       
    private static String extractQrcLyricContent(String text) {
        int idx = text.indexOf("LyricContent=");
        if (idx < 0) {
            return text;
        }
        int quoteStart = text.indexOf('"', idx);
        if (quoteStart < 0) {
            return text;
        }
        int quoteEnd = text.indexOf('"', quoteStart + 1);
        if (quoteEnd < 0) {
            return text;
        }
        return text.substring(quoteStart + 1, quoteEnd);
    }
}
