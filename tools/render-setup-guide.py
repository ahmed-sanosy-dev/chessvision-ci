from PIL import Image, ImageDraw, ImageFont
im = Image.new('RGB', (540, 680), '#10151f')
d = ImageDraw.Draw(im)
en = '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
ar = '/usr/share/fonts/truetype/noto/NotoSansArabicUI-Regular.ttf'
def text(pos, value, size, color, rtl=False, anchor=None):
    d.text(pos, value, font=ImageFont.truetype(ar if rtl else en, size), fill=color, direction='rtl' if rtl else 'ltr', anchor=anchor)
text((24, 20), 'Setup guide mockup | Not an Android screenshot', 17, '#bdc8db')
d.rounded_rectangle((24, 62, 516, 648), radius=20, fill='#192331', outline='#29374a')
text((488, 109), 'إعداد الرقعة لأول مرة', 31, '#f0f3f8', True, 'rm')
text((488, 184), '١. ابدأ التصوير', 25, '#64e7a6', True, 'rm')
text((320, 184), '✓', 22, '#64e7a6', anchor='rm')
for y, label, button, active in [(246,'٢. افتح رقعة الشطرنج، وبعدين ارجع','Use this screen',True),(362,'٣. حدد أركان الرقعة','Corners',False),(478,'٤. علّمه الرقعة','Board review',False)]:
    text((488,y),label,24,'#f0f3f8',True,'rm')
    d.rounded_rectangle((305,y+30,488,y+79),radius=20,fill='#64e7a6' if active else '#303b4b')
    text((397,y+54),button,17,'#122719' if active else '#bac2cf',anchor='mm')
text((488,612),'Skip',19,'#64e7a6',anchor='rm')
im.save('/downloads/chessvision-setup-preview.png')
