package dev.bustling;

public record UiRect(int x, int y, int w, int h) {
   public static final UiRect EMPTY = new UiRect(0, 0, 0, 0);

   public UiRect(int x, int y, int w, int h) {
      w = Math.max(0, w);
      h = Math.max(0, h);
      this.h = h;
      this.w = w;
      this.x = x;
      this.y = y;
   }

   public static UiRect of(int var0, int var1, int var2, int var3) {
      return new UiRect(var0, var1, var2, var3);
   }

   public static UiRect fromBounds(int var0, int var1, int var2, int var3) {
      return new UiRect(var0, var1, Math.max(0, var2 - var0), Math.max(0, var3 - var1));
   }

   public int right() {
      return this.x + this.w;
   }

   public int bottom() {
      return this.y + this.h;
   }

   public int centerX() {
      return this.x + this.w / 2;
   }

   public int centerY() {
      return this.y + this.h / 2;
   }

   public boolean isEmpty() {
      return this.w <= 0 || this.h <= 0;
   }

   public boolean contains(double var1, double var3) {
      return !this.isEmpty() && var1 >= this.x && var1 < this.right() && var3 >= this.y && var3 < this.bottom();
   }

   public UiRect inset(int var1) {
      return this.inset(var1, var1, var1, var1);
   }

   public UiRect inset(int var1, int var2) {
      return this.inset(var1, var2, var1, var2);
   }

   public UiRect inset(int var1, int var2, int var3, int var4) {
      int var5 = this.x + var1;
      int var6 = this.y + var2;
      int var7 = Math.max(0, this.w - var1 - var3);
      int var8 = Math.max(0, this.h - var2 - var4);
      return new UiRect(var5, var6, var7, var8);
   }

   public UiRect translate(int var1, int var2) {
      return new UiRect(this.x + var1, this.y + var2, this.w, this.h);
   }

   public UiRect topSlice(int var1) {
      return new UiRect(this.x, this.y, this.w, Math.min(this.h, Math.max(0, var1)));
   }

   public UiRect trimTop(int var1, int var2) {
      int var3 = Math.min(this.h, Math.max(0, var1) + Math.max(0, var2));
      return new UiRect(this.x, this.y + var3, this.w, this.h - var3);
   }

   public UiRect bottomSlice(int var1) {
      int var2 = Math.min(this.h, Math.max(0, var1));
      return new UiRect(this.x, this.y + this.h - var2, this.w, var2);
   }

   public UiRect trimBottom(int var1, int var2) {
      int var3 = Math.min(this.h, Math.max(0, var1) + Math.max(0, var2));
      return new UiRect(this.x, this.y, this.w, this.h - var3);
   }

   public UiRect leftSlice(int var1) {
      return new UiRect(this.x, this.y, Math.min(this.w, Math.max(0, var1)), this.h);
   }

   public UiRect trimLeft(int var1, int var2) {
      int var3 = Math.min(this.w, Math.max(0, var1) + Math.max(0, var2));
      return new UiRect(this.x + var3, this.y, this.w - var3, this.h);
   }

   public UiRect rightSlice(int var1) {
      int var2 = Math.min(this.w, Math.max(0, var1));
      return new UiRect(this.x + this.w - var2, this.y, var2, this.h);
   }

   public UiRect trimRight(int var1, int var2) {
      int var3 = Math.min(this.w, Math.max(0, var1) + Math.max(0, var2));
      return new UiRect(this.x, this.y, this.w - var3, this.h);
   }

   public UiRect[] columns(int var1, int var2) {
      if (var1 <= 0) {
         return new UiRect[0];
      } else {
         int var3 = Math.max(0, var2);
         int var4 = Math.max(0, this.w - var3 * (var1 - 1));
         int var5 = var4 / var1;
         int var6 = var4 % var1;
         UiRect[] var7 = new UiRect[var1];
         int var8 = this.x;

         for (int var9 = 0; var9 < var1; var9++) {
            int var10 = var5 + (var9 < var6 ? 1 : 0);
            var7[var9] = new UiRect(var8, this.y, var10, this.h);
            var8 += var10 + var3;
         }

         return var7;
      }
   }

   public UiRect[] rows(int var1, int var2) {
      if (var1 <= 0) {
         return new UiRect[0];
      } else {
         int var3 = Math.max(0, var2);
         int var4 = Math.max(0, this.h - var3 * (var1 - 1));
         int var5 = var4 / var1;
         int var6 = var4 % var1;
         UiRect[] var7 = new UiRect[var1];
         int var8 = this.y;

         for (int var9 = 0; var9 < var1; var9++) {
            int var10 = var5 + (var9 < var6 ? 1 : 0);
            var7[var9] = new UiRect(this.x, var8, this.w, var10);
            var8 += var10 + var3;
         }

         return var7;
      }
   }

   public UiRect center(int var1, int var2) {
      int var3 = Math.min(this.w, Math.max(0, var1));
      int var4 = Math.min(this.h, Math.max(0, var2));
      return new UiRect(this.x + (this.w - var3) / 2, this.y + (this.h - var4) / 2, var3, var4);
   }

   public UiRect intersect(UiRect var1) {
      if (var1 != null && !this.isEmpty() && !var1.isEmpty()) {
         int var2 = Math.max(this.x, var1.x);
         int var3 = Math.max(this.y, var1.y);
         int var4 = Math.min(this.right(), var1.right());
         int var5 = Math.min(this.bottom(), var1.bottom());
         return fromBounds(var2, var3, var4, var5);
      } else {
         return EMPTY;
      }
   }

   public UiRect clampInside(UiRect var1) {
      if (var1 != null && !var1.isEmpty()) {
         int var2 = Math.min(this.w, var1.w);
         int var3 = Math.min(this.h, var1.h);
         int var4 = Compat1201.clamp((long)this.x, var1.x, var1.right() - var2);
         int var5 = Compat1201.clamp((long)this.y, var1.y, var1.bottom() - var3);
         return new UiRect(var4, var5, var2, var3);
      } else {
         return EMPTY;
      }
   }

   public static UiRect fitCentered(int var0, int var1, int var2, int var3, int var4, int var5, int var6, int var7) {
      int var8 = Math.max(0, var2 - var4 - var6);
      int var9 = Math.max(0, var3 - var5 - var7);
      int var10 = Math.min(Math.max(0, var0), var8);
      int var11 = Math.min(Math.max(0, var1), var9);
      int var12 = var4 + (var8 - var10) / 2;
      int var13 = var5 + (var9 - var11) / 2;
      return new UiRect(var12, var13, var10, var11);
   }

   public static UiRect placeDropdown(UiRect var0, int var1, int var2, int var3, UiRect var4) {
      int var5 = Math.min(Math.max(0, var1), var4.w);
      int var6 = Math.min(Math.max(0, var2), var4.h);
      int var7 = var0.bottom() + var3;
      int var8 = var0.y() - var3 - var6;
      int var9 = var7 + var6 <= var4.bottom() ? var7 : (var8 >= var4.y() ? var8 : Compat1201.clamp((long)var7, var4.y(), var4.bottom() - var6));
      int var10 = Compat1201.clamp((long)var0.x(), var4.x(), var4.right() - var5);
      return new UiRect(var10, var9, var5, var6);
   }

   public static UiRect placeNearCursor(int var0, int var1, int var2, int var3, int var4, UiRect var5) {
      int var6 = Math.min(Math.max(0, var2), var5.w);
      int var7 = Math.min(Math.max(0, var3), var5.h);
      int var8 = var0 + var4 + var6 <= var5.right() ? var0 + var4 : var0 - var4 - var6;
      int var9 = var1 + var4 + var7 <= var5.bottom() ? var1 + var4 : var1 - var4 - var7;
      var8 = Compat1201.clamp((long)var8, var5.x(), var5.right() - var6);
      var9 = Compat1201.clamp((long)var9, var5.y(), var5.bottom() - var7);
      return new UiRect(var8, var9, var6, var7);
   }
}
