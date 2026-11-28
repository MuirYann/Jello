package com.mentalfrostbyte.jello.util.game.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;
import org.newdawn.slick.opengl.InternalTextureLoader;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.opengl.TextureImpl;

import java.awt.image.BufferedImage;

   
                                                                                         
                                                                           
                                                  
  
                                    
  
                         
       
                                                   
                                                                          
                                                                        
                                                     
                                                                            
                                                         
                                           
                                                                           
                                                                           
                                                                   
                                                                             
                                                                          
                                             
        
  
                                                                          
                                                                             
                                                                             
                                                                   
                                                                             
                                                       
                                                                   
                                                                        
                                                                            
  
                                         
  
                                       
       
                                                                           
                                                                 
                                                                       
                                                                      
                                                                      
                                               
                                                                
                                                                           
                                              
                                                                     
                                                                           
        
  
                                                                            
                                                                           
                                                                        
  
                     
  
                                                                            
                                   
   
public final class SafeTextureUploader {
    private static final boolean DEBUG_THUMBNAIL_UPLOAD =
            Boolean.getBoolean("jello.debugThumbnailUpload");

    private SafeTextureUploader() {}

                                                                
    public static Texture upload(String name, BufferedImage image) {
        return upload(name, image, GL11.GL_LINEAR, GL11.GL_LINEAR);
    }

                                                                                            
    public static Texture upload(String name, BufferedImage image, boolean forceFinish) {
        return upload(name, image, GL11.GL_LINEAR, GL11.GL_LINEAR, forceFinish);
    }

                                                                                      
    public static Texture upload(String name, BufferedImage image, boolean forceFinish,
                                 Boolean uploadReserved, int frameUploadCount) {
        return upload(name, image, GL11.GL_LINEAR, GL11.GL_LINEAR,
                forceFinish, uploadReserved, frameUploadCount);
    }

       
                                                                              
                                                                               
                                                                            
       
    public static Texture upload(String name, BufferedImage image, int minFilter, int magFilter) {
        return upload(name, image, minFilter, magFilter, true);
    }

    public static Texture upload(String name, BufferedImage image, int minFilter, int magFilter,
                                 boolean forceFinish) {
        return upload(name, image, minFilter, magFilter, forceFinish, null, -1);
    }

    public static Texture upload(String name, BufferedImage image, int minFilter, int magFilter,
                                 boolean forceFinish, Boolean uploadReserved, int frameUploadCount) {
        long startedNs = shouldLogUpload(name) ? System.nanoTime() : 0L;
        boolean success = false;
        if (image == null) return null;

        final int origW = image.getWidth();
        final int origH = image.getHeight();
        if (origW <= 0 || origH <= 0) return null;

                                                                        
                                                                           
        int texW = 2;
        while (texW < origW) texW *= 2;
        int texH = 2;
        while (texH < origH) texH *= 2;

        final long byteCount = (long) origW * origH * 4L;

                                                                         
                                                                      
                                                                         
                                               
        final long TAIL_PAD = 4096L;
        final long allocBytes = byteCount + TAIL_PAD;

                                                                       
          
                                                                             
                                                                              
                                                                  
                                                                      
                                                                           
                                                                         
                                                   
        final long ptr = MemoryUtil.nmemCalloc(1L, allocBytes);
        if (ptr == 0L) return null;

        int textureID = 0;
        try {
                                                                      
              
                                                                          
                                                                      
                                                                       
                                                                      
            int[] pixels;
            boolean directIntBuffer = false;
            if (image.getType() == BufferedImage.TYPE_INT_ARGB
                    || image.getType() == BufferedImage.TYPE_INT_RGB) {
                int[] buf = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
                                                                               
                if (buf.length == origW * origH) {
                    pixels = buf;
                    directIntBuffer = true;
                } else {
                    pixels = new int[origW * origH];
                    image.getRGB(0, 0, origW, origH, pixels, 0, origW);
                }
            } else {
                pixels = new int[origW * origH];
                image.getRGB(0, 0, origW, origH, pixels, 0, origW);
            }

            if (directIntBuffer) {
                                                                                
                for (int i = 0; i < pixels.length; i++) {
                    final int argb = pixels[i];
                    final int a = (argb >>> 24) & 0xFF;
                    final int r = (argb >>> 16) & 0xFF;
                    final int g = (argb >>>  8) & 0xFF;
                    final int b = (argb       ) & 0xFF;
                    final int abgr = (a << 24) | (b << 16) | (g << 8) | r;
                    MemoryUtil.memPutInt(ptr + ((long) i) * 4L, abgr);
                }
            } else {
                for (int y = 0; y < origH; y++) {
                    final long rowBase = ptr + ((long) y * origW) * 4L;
                    final int srcRow = y * origW;
                    for (int x = 0; x < origW; x++) {
                        final int argb = pixels[srcRow + x];
                        final int a = (argb >>> 24) & 0xFF;
                        final int r = (argb >>> 16) & 0xFF;
                        final int g = (argb >>>  8) & 0xFF;
                        final int b = (argb       ) & 0xFF;
                        final int abgr = (a << 24) | (b << 16) | (g << 8) | r;
                        MemoryUtil.memPutInt(rowBase + ((long) x) * 4L, abgr);
                    }
                }
            }

                                                          
            textureID = InternalTextureLoader.createTextureID();
            final TextureImpl texture = new TextureImpl(name, GL11.GL_TEXTURE_2D, textureID);
            texture.setWidth(origW);
            texture.setHeight(origH);
            texture.setTextureWidth(texW);
            texture.setTextureHeight(texH);
            texture.setAlpha(true);

            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureID);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, minFilter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, magFilter);
                                                                          
                                                                          
                                                                           
                                                                        
                                                                          
                                                                           
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 33071);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 33071);

            final int prevUnpackSwapBytes = GL11.glGetInteger(GL11.GL_UNPACK_SWAP_BYTES);
            final int prevUnpackLsbFirst = GL11.glGetInteger(GL11.GL_UNPACK_LSB_FIRST);
            final int prevUnpackRowLength = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
            final int prevUnpackSkipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
            final int prevUnpackSkipPixels = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
            final int prevUnpackAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
            GL11.glPixelStorei(GL11.GL_UNPACK_SWAP_BYTES, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_LSB_FIRST, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
            try {
                                                                           
                                                                              
                                                                            
                                                                          
                                                                           
                  
                                                                      
                                                                         
                                                                         
                                                                         
                                                                      
                                                                        
                                                                            
                                                                       
                                                                           
                                                                    
                GL11.glTexImage2D(
                        GL11.GL_TEXTURE_2D,
                        0,
                        GL11.GL_RGBA,
                        texW, texH,
                        0,
                        GL11.GL_RGBA,
                        GL11.GL_UNSIGNED_BYTE,
                        (java.nio.IntBuffer) null);

                                                                             
                                                                 
                                                                         
                                                                         
                                                                         
                                                                          
                                                                          
                GL11.glTexSubImage2D(
                        GL11.GL_TEXTURE_2D,
                        0,
                        0, 0,
                        origW, origH,
                        GL11.GL_RGBA,
                        GL11.GL_UNSIGNED_BYTE,
                        ptr);

                if (forceFinish) {
                                                                            
                                                                              
                                         
                    GL11.glFinish();
                } else {
                                                                           
                                                                       
                    GL11.glFlush();
                }
            } finally {
                GL11.glPixelStorei(GL11.GL_UNPACK_SWAP_BYTES, prevUnpackSwapBytes);
                GL11.glPixelStorei(GL11.GL_UNPACK_LSB_FIRST, prevUnpackLsbFirst);
                GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, prevUnpackRowLength);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, prevUnpackSkipRows);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, prevUnpackSkipPixels);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevUnpackAlign);
            }

            success = true;
            return texture;
        } catch (Throwable t) {
                                                                                            
            t.printStackTrace();
            if (textureID != 0) {
                try { GL11.glDeleteTextures(textureID); } catch (Throwable ignored) {}
            }
            return null;
        } finally {
                                              
                                                                                  
                                                                                          
                                                                                             
                                                                           
                                                                 
            MemoryUtil.nmemFree(ptr);
            logUpload(name, origW, origH, startedNs, forceFinish, uploadReserved,
                    frameUploadCount, success, false);
        }
    }

    public static void logUploadSkipped(String name, BufferedImage image,
                                        Boolean uploadReserved, int frameUploadCount) {
        if (!shouldLogUpload(name)) {
            return;
        }

        int width = image == null ? 0 : image.getWidth();
        int height = image == null ? 0 : image.getHeight();
        logUpload(name, width, height, 0L, false, uploadReserved,
                frameUploadCount, false, true);
    }

    private static boolean shouldLogUpload(String name) {
        if (!DEBUG_THUMBNAIL_UPLOAD || name == null) {
            return false;
        }

        return name.startsWith("thumb_")
                || name.startsWith("music_bg")
                || name.startsWith("music_cover");
    }

    private static void logUpload(String name, int width, int height, long startedNs,
                                  boolean forceFinish, Boolean uploadReserved,
                                  int frameUploadCount, boolean success, boolean skipped) {
        if (!shouldLogUpload(name)) {
            return;
        }

        double elapsedMs = startedNs == 0L ? 0.0 : (System.nanoTime() - startedNs) / 1_000_000.0;
        System.out.printf(
                "[MusicThumbnailUpload] tex=%s size=%dx%d thumbBlur=%s ms=%.3f thread=%s reserved=%s frameUploads=%d finish=%s success=%s skipped=%s%n",
                name,
                width,
                height,
                name.startsWith("thumb_blur_"),
                elapsedMs,
                Thread.currentThread().getName(),
                uploadReserved == null ? "n/a" : uploadReserved.toString(),
                frameUploadCount,
                forceFinish,
                success,
                skipped);
    }
}
