package com.mentalfrostbyte.jello.util.client.network.qqmusic;

import java.util.List;
import java.util.Locale;

   
                    
  
                                                 
                                               
                                       
                          
   
public class QQMusicMatcher {

            
    private static final double NAME_WEIGHT = 0.5;
    private static final double ARTIST_WEIGHT = 0.25;
    private static final double DURATION_WEIGHT = 0.25;

                     
    private static final double MIN_ACCEPT_SCORE = 0.55;

                               
                                                  
    private static final long MAX_DURATION_DIFF_MS = 15000L;

                              
    public static class MatchResult {
        public final QQMusicApi.QQTrack track;
        public final double score;

        public MatchResult(QQMusicApi.QQTrack track, double score) {
            this.track = track;
            this.score = score;
        }
    }

       
                           
      
                                     
                                         
                                     
                                                    
                                       
       
    public static MatchResult match(List<QQMusicApi.QQTrack> candidates,
                                    String targetName, String targetArtist, long targetDurMs) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }

        QQMusicApi.QQTrack best = null;
        double bestScore = -1.0;

        for (QQMusicApi.QQTrack c : candidates) {
            if (isDurationMismatch(c, targetDurMs)) {
                continue;
            }
            double score = score(c, targetName, targetArtist, targetDurMs);
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }

        if (best == null || bestScore < MIN_ACCEPT_SCORE) {
            return null;
        }
        return new MatchResult(best, bestScore);
    }

                                      
    private static boolean isDurationMismatch(QQMusicApi.QQTrack c, long targetDurMs) {
        return targetDurMs > 0 && c.durationMs > 0
                && Math.abs(targetDurMs - c.durationMs) >= MAX_DURATION_DIFF_MS;
    }

    private static double score(QQMusicApi.QQTrack c,
                                String targetName, String targetArtist, long targetDurMs) {
        double nameScore = similarity(normalize(targetName), normalize(c.name));

        double artistScore;
        String ta = normalize(targetArtist);
        String ca = normalize(c.artist);
        if (ta.isEmpty() || ca.isEmpty()) {
            artistScore = 0.5;                      
        } else if (ca.contains(ta) || ta.contains(ca)) {
            artistScore = 1.0;                               
        } else {
            artistScore = similarity(ta, ca);
        }

        double durationScore;
        if (targetDurMs <= 0 || c.durationMs <= 0) {
            durationScore = 0.5;           
        } else {
            long diff = Math.abs(targetDurMs - c.durationMs);
                                              
            if (diff <= 3000L) {
                durationScore = 1.0;
            } else if (diff >= 15000L) {
                durationScore = 0.0;
            } else {
                durationScore = 1.0 - (double) (diff - 3000L) / 12000.0;
            }
        }

        return NAME_WEIGHT * nameScore
                + ARTIST_WEIGHT * artistScore
                + DURATION_WEIGHT * durationScore;
    }

       
                                                
                                                            
                                                   
       
    private static String normalize(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT);
                             
        t = t.replaceAll("[\\(（\\[【].*?[\\)）\\]】]", "");
                                                            
                                
        t = t.replaceAll("(?i)(?:^|[\\s\\-_/])(?:feat|ft|featuring)\\.?\\s*.*$", "");
                      
        t = t.replaceAll("[\\s\\-_·,，.。!！?？'\"]", "");
        return t.trim();
    }

       
                                          
       
    private static double similarity(String a, String b) {
        if (a.isEmpty() && b.isEmpty()) return 1.0;
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        if (a.equals(b)) return 1.0;

        int dist = levenshtein(a, b);
        int maxLen = Math.max(a.length(), b.length());
        return 1.0 - (double) dist / (double) maxLen;
    }

    private static int levenshtein(String a, String b) {
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] curr = new int[m + 1];

        for (int j = 0; j <= m; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= n; i++) {
            curr[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(prev[j] + 1, curr[j - 1] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[m];
    }
}
