#!/usr/bin/env python3
"""Builds 8-Bit Den's Famicom Disk System TEST KIT (all original work, CC0 / public domain):

  den-test-bios.rom            8 KB stand-in for disksys.rom. NOT Nintendo's BIOS: a tiny test
                               program that drives the disk registers directly. It exists only so
                               disk features can be tested without the real (copyrighted) BIOS.
  Den FDS Test (2 sides).fds   one disk, side A + side B
  Den FDS Test (2 sides).zip   the same, zipped
  Den FDS Test (2 disks).fds   two disks, four sides

On screen: which disk/side is in the drive, a counter saved ON THE DISK,
  A = save counter+1 to the disk, B = ask the BIOS (routine $E445) for the other side
  (8-Bit Den's automatic side switching answers it), SELECT = a deliberately long load.
"""
import os, struct, sys, zipfile

OUT = sys.argv[1] if len(sys.argv) > 1 else "."

# ------------------------------------------------------------------ tiny 6502 assembler
OPS = {
 ('LDA','imm'):0xA9,('LDA','zp'):0xA5,('LDA','abs'):0xAD,('LDA','absx'):0xBD,('LDA','absy'):0xB9,('LDA','indy'):0xB1,
 ('STA','zp'):0x85,('STA','abs'):0x8D,('STA','absx'):0x9D,('STA','absy'):0x99,
 ('LDX','imm'):0xA2,('LDX','zp'):0xA6,('LDY','imm'):0xA0,('STX','zp'):0x86,('STY','zp'):0x84,
 ('INX','imp'):0xE8,('INY','imp'):0xC8,('DEX','imp'):0xCA,('DEY','imp'):0x88,('INC','zp'):0xE6,('DEC','zp'):0xC6,
 ('INC','abs'):0xEE,('CMP','imm'):0xC9,('CMP','zp'):0xC5,('CMP','abs'):0xCD,('CPX','imm'):0xE0,('CPY','imm'):0xC0,
 ('BNE','rel'):0xD0,('BEQ','rel'):0xF0,('BPL','rel'):0x10,('BMI','rel'):0x30,('BCC','rel'):0x90,('BCS','rel'):0xB0,
 ('JMP','abs'):0x4C,('JSR','abs'):0x20,('RTS','imp'):0x60,('RTI','imp'):0x40,('SEI','imp'):0x78,('CLD','imp'):0xD8,
 ('TXS','imp'):0x9A,('AND','imm'):0x29,('AND','zp'):0x25,('ORA','imm'):0x09,('EOR','imm'):0x49,('LSR','imp'):0x4A,
 ('ROL','zp'):0x26,('CLC','imp'):0x18,('SEC','imp'):0x38,('ADC','imm'):0x69,('SBC','imm'):0xE9,('BIT','abs'):0x2C,
 ('TAX','imp'):0xAA,('TXA','imp'):0x8A,('PHA','imp'):0x48,('PLA','imp'):0x68,
}
SIZE = {'imm':2,'zp':2,'abs':3,'absx':3,'absy':3,'indy':2,'rel':2,'imp':1}

class Asm:
    def __init__(self, org):
        self.org = org; self.items = []; self.labels = {}
    def L(self, name): self.items.append(('label', name))
    def __call__(self, op, mode='imp', arg=None): self.items.append(('ins', op, mode, arg))
    def db(self, data): self.items.append(('db', bytes(data)))
    def assemble(self):
        for pass_ in (0, 1):
            pc = self.org; out = bytearray()
            for it in self.items:
                if it[0] == 'label': self.labels[it[1]] = pc; continue
                if it[0] == 'db': out += it[1]; pc += len(it[1]); continue
                _, op, mode, arg = it
                code = OPS[(op, mode)]
                val = self.labels.get(arg, 0) if isinstance(arg, str) and not arg.startswith('<') and not arg.startswith('>') else arg
                if isinstance(arg, str) and arg[0] in '<>':
                    full = self.labels.get(arg[1:], 0)
                    val = (full & 0xFF) if arg[0] == '<' else (full >> 8)
                out.append(code)
                if mode == 'rel':
                    off = (val - (pc + 2)) if pass_ else 0
                    if pass_ and not -128 <= off <= 127: raise ValueError('branch too far: %s' % arg)
                    out.append(off & 0xFF)
                elif SIZE[mode] == 2: out.append(val & 0xFF)
                elif SIZE[mode] == 3: out += struct.pack('<H', val & 0xFFFF)
                pc += SIZE[mode]
        return bytes(out)

# ------------------------------------------------------------------ 5x7 font (ASCII 0x20-0x5A)
G = {
' ':["     "]*7,
'A':[" ### ","#   #","#   #","#####","#   #","#   #","#   #"],'B':["#### ","#   #","#   #","#### ","#   #","#   #","#### "],
'C':[" ### ","#   #","#    ","#    ","#    ","#   #"," ### "],'D':["#### ","#   #","#   #","#   #","#   #","#   #","#### "],
'E':["#####","#    ","#    ","#### ","#    ","#    ","#####"],'F':["#####","#    ","#    ","#### ","#    ","#    ","#    "],
'G':[" ### ","#   #","#    ","# ###","#   #","#   #"," ####"],'H':["#   #","#   #","#   #","#####","#   #","#   #","#   #"],
'I':[" ### ","  #  ","  #  ","  #  ","  #  ","  #  "," ### "],'J':["  ###","   # ","   # ","   # ","   # ","#  # "," ##  "],
'K':["#   #","#  # ","# #  ","##   ","# #  ","#  # ","#   #"],'L':["#    ","#    ","#    ","#    ","#    ","#    ","#####"],
'M':["#   #","## ##","# # #","# # #","#   #","#   #","#   #"],'N':["#   #","##  #","# # #","#  ##","#   #","#   #","#   #"],
'O':[" ### ","#   #","#   #","#   #","#   #","#   #"," ### "],'P':["#### ","#   #","#   #","#### ","#    ","#    ","#    "],
'Q':[" ### ","#   #","#   #","#   #","# # #","#  # "," ## #"],'R':["#### ","#   #","#   #","#### ","# #  ","#  # ","#   #"],
'S':[" ####","#    ","#    "," ### ","    #","    #","#### "],'T':["#####","  #  ","  #  ","  #  ","  #  ","  #  ","  #  "],
'U':["#   #","#   #","#   #","#   #","#   #","#   #"," ### "],'V':["#   #","#   #","#   #","#   #","#   #"," # # ","  #  "],
'W':["#   #","#   #","#   #","# # #","# # #","# # #"," # # "],'X':["#   #","#   #"," # # ","  #  "," # # ","#   #","#   #"],
'Y':["#   #","#   #"," # # ","  #  ","  #  ","  #  ","  #  "],'Z':["#####","    #","   # ","  #  "," #   ","#    ","#####"],
'0':[" ### ","#   #","#  ##","# # #","##  #","#   #"," ### "],'1':["  #  "," ##  ","  #  ","  #  ","  #  ","  #  "," ### "],
'2':[" ### ","#   #","    #","   # ","  #  "," #   ","#####"],'3':["#### ","    #","    #"," ### ","    #","    #","#### "],
'4':["   # ","  ## "," # # ","#  # ","#####","   # ","   # "],'5':["#####","#    ","#### ","    #","    #","#   #"," ### "],
'6':[" ### ","#    ","#    ","#### ","#   #","#   #"," ### "],'7':["#####","    #","   # ","  #  "," #   "," #   "," #   "],
'8':[" ### ","#   #","#   #"," ### ","#   #","#   #"," ### "],'9':[" ### ","#   #","#   #"," ####","    #","    #"," ### "],
':':["     ","  #  ","  #  ","     ","  #  ","  #  ","     "],'-':["     ","     ","     ","#####","     ","     ","     "],
'.':["     ","     ","     ","     ","     "," ##  "," ##  "],'+':["     ","  #  ","  #  ","#####","  #  ","  #  ","     "],
'(':["   # ","  #  "," #   "," #   "," #   ","  #  ","   # "],')':[" #   ","  #  ","   # ","   # ","   # ","  #  "," #   "],
}
def font_bytes():
    out = bytearray()
    for c in range(0x20, 0x5B):
        rows = G.get(chr(c), ["     "]*7)
        for r in rows: out.append(int(r.replace('#','1').replace(' ','0') + '000', 2))
        out.append(0)
    return bytes(out)   # 59 glyphs x 8 bytes (plane 0 only)

# ------------------------------------------------------------------ the test BIOS program
JOY, PREV, PRESSED, STATUS, ASKED, COUNT, NODISK, TICK, TMP = 0x10,0x11,0x12,0x13,0x14,0x17,0x19,0x1A,0x18
SIDE_SEEN, DISK_SEEN, EMPTY_SEEN = 0x1B, 0x1C, 0x1D
HDR = 0x0200  # header buffer (56 bytes)
ID = 0x0300

a = Asm(0xE500)
def ldptr(lab):  # $02/$03 <- string address
    a('LDA','imm','<'+lab); a('STA','zp',0x02); a('LDA','imm','>'+lab); a('STA','zp',0x03)
def at(row, col):
    addr = 0x2000 + row*32 + col
    a('LDA','imm',addr>>8); a('STA','abs',0x2006); a('LDA','imm',addr&0xFF); a('STA','abs',0x2006)
def text(row, col, lab): at(row, col); ldptr(lab); a('JSR','abs','PRINT')
_n = [0]
INV = {'BNE':'BEQ','BEQ':'BNE','BCC':'BCS','BCS':'BCC','BPL':'BMI','BMI':'BPL'}
def longb(op, target):  # branch of any distance: inverse branch over a JMP
    _n[0] += 1; skip = '_skip%d' % _n[0]
    a(INV[op],'rel',skip); a('JMP','abs',target); a.L(skip)

a.L('RESET')
a('SEI'); a('CLD'); a('LDX','imm',0xFF); a('TXS')
a('LDA','imm',0); a('STA','abs',0x2000); a('STA','abs',0x2001)
a('LDA','imm',0x83); a('STA','abs',0x4023)
a('JSR','abs','WAITVB'); a('JSR','abs','WAITVB')
# font -> CHR RAM tiles 0x20.. (address $0200)
a('LDA','imm',0x02); a('STA','abs',0x2006); a('LDA','imm',0x00); a('STA','abs',0x2006)
a('LDA','imm','<FONT'); a('STA','zp',0x04); a('LDA','imm','>FONT'); a('STA','zp',0x05)
a('LDX','imm',59)
a.L('fontglyph')
a('LDY','imm',0)
a.L('fontrow'); a('LDA','indy',0x04); a('STA','abs',0x2007); a('INY'); a('CPY','imm',8); a('BNE','rel','fontrow')
a('LDA','imm',0); a('LDY','imm',8)
a.L('fontzero'); a('STA','abs',0x2007); a('DEY'); a('BNE','rel','fontzero')
a('LDA','zp',0x04); a('CLC'); a('ADC','imm',8); a('STA','zp',0x04); a('BCC','rel','fontnc'); a('INC','zp',0x05)
a.L('fontnc'); a('DEX'); a('BNE','rel','fontglyph')
# palette
a('LDA','imm',0x3F); a('STA','abs',0x2006); a('LDA','imm',0x00); a('STA','abs',0x2006)
a('LDA','imm',0x0F); a('STA','abs',0x2007); a('LDA','imm',0x30); a('STA','abs',0x2007)
a('LDA','imm',0); a('STA','zp',STATUS); a('STA','zp',PREV); a('STA','zp',TICK)
a('JSR','abs','READHDR'); a('JSR','abs','DRAW')

a.L('MAIN')
a('JSR','abs','WAITVB'); a('JSR','abs','READJOY')
a('LDA','zp',PRESSED); a('AND','imm',0x80); longb('BEQ','notA')
a('JSR','abs','READHDR'); a('LDA','zp',NODISK); longb('BNE','redraw')
a('INC','abs',HDR+0x34); a('JSR','abs','WRITEHDR'); a('JSR','abs','READHDR')
a('LDA','imm',1); a('STA','zp',STATUS); a('JMP','abs','redraw')
a.L('notA')
a('LDA','zp',PRESSED); a('AND','imm',0x40); longb('BEQ','notB')
a('JSR','abs','READHDR'); a('LDA','zp',NODISK); longb('BNE','redraw')
a('LDX','imm',0)
a.L('copyid'); a('LDA','absx',HDR+0x0F); a('STA','absx',ID); a('INX'); a('CPX','imm',10); a('BNE','rel','copyid')
a('LDA','abs',ID+6); a('EOR','imm',1); a('STA','abs',ID+6); a('STA','zp',ASKED)
a('LDA','imm',0x00); a('STA','zp',0x00); a('LDA','imm',0x03); a('STA','zp',0x01)
a('JSR','abs',0xE445)                       # "is this the disk I want?" (8-Bit Den switches sides here)
a('JSR','abs','READHDR'); a('LDA','imm',2); a('STA','zp',STATUS); a('JMP','abs','redraw')
a.L('notB')
a('LDA','zp',PRESSED); a('AND','imm',0x20); longb('BEQ','notSel')
a('LDA','imm',5); a('STA','zp',STATUS); a('JSR','abs','DRAW')
a('LDA','imm',240); a('STA','zp',COUNT)      # ~4 seconds of disk reading at normal speed
a.L('longload')
a('JSR','abs','WAITVB')
a('LDA','imm',0x0E); a('STA','abs',0x4025); a('LDA','imm',0x4C); a('STA','abs',0x4025)
a('LDA','abs',0x4031); a('LDA','imm',0x0C); a('STA','abs',0x4025)
a('DEC','zp',COUNT); a('BNE','rel','longload')
a('JSR','abs','READHDR'); a('LDA','imm',3); a('STA','zp',STATUS); a('JMP','abs','redraw')
a.L('notSel')
# every ~half second: notice a side the player put in with the app's disk button
a('INC','zp',TICK); a('LDA','zp',TICK); a('AND','imm',0x1F); longb('BNE','MAINJ')
a('JSR','abs','READHDR')
a('LDA','zp',NODISK); a('CMP','zp',EMPTY_SEEN); longb('BNE','redraw')
a('LDA','abs',HDR+0x15); a('CMP','zp',SIDE_SEEN); longb('BNE','redraw')
a('LDA','abs',HDR+0x16); a('CMP','zp',DISK_SEEN); longb('BNE','redraw')
a.L('MAINJ'); a('JMP','abs','MAIN')
a.L('redraw'); a('JSR','abs','DRAW'); a('JMP','abs','MAIN')

# --- READHDR: reads block 1 (56 bytes) of the inserted side into HDR, or sets NODISK
a.L('READHDR')
a('LDA','abs',0x4032); a('AND','imm',1); a('BEQ','rel','rhdisk')
a('LDA','imm',1); a('STA','zp',NODISK); a('RTS')
a.L('rhdisk')
a('LDA','imm',0); a('STA','zp',NODISK)
a('LDA','imm',0x0E); a('STA','abs',0x4025)      # transfer reset, read mode
a('LDA','imm',0x4C); a('STA','abs',0x4025)      # start block 1
a('LDX','imm',0)
a.L('rhloop'); a('LDA','abs',0x4031); a('STA','absx',HDR); a('INX'); a('CPX','imm',56); a('BNE','rel','rhloop')
a('LDA','imm',0x0C); a('STA','abs',0x4025)
a('RTS')

# --- WRITEHDR: writes HDR back as block 1 (the counter lives in byte $34, "rewrite count")
a.L('WRITEHDR')
a('LDA','imm',0x0A); a('STA','abs',0x4025)      # transfer reset, write mode
a('LDA','imm',0x48); a('STA','abs',0x4025)      # start block 1
a('LDA','imm',0); a('STA','abs',0x4024)         # gap byte (skipped by the drive)
a('LDX','imm',0)
a.L('whloop'); a('LDA','absx',HDR); a('STA','abs',0x4024); a('INX'); a('CPX','imm',56); a('BNE','rel','whloop')
a('LDA','imm',0x0C); a('STA','abs',0x4025)
a('RTS')

# --- READJOY
a.L('READJOY')
a('LDA','imm',1); a('STA','abs',0x4016); a('LDA','imm',0); a('STA','abs',0x4016); a('STA','zp',JOY)
a('LDX','imm',8)
a.L('joyloop'); a('LDA','abs',0x4016); a('LSR'); a('ROL','zp',JOY); a('DEX'); a('BNE','rel','joyloop')
a('LDA','zp',PREV); a('EOR','imm',0xFF); a('AND','zp',JOY); a('STA','zp',PRESSED)
a('LDA','zp',JOY); a('STA','zp',PREV); a('RTS')

a.L('WAITVB'); a('BIT','abs',0x2002); a('BPL','rel','WAITVB'); a('RTS')

# --- PRINT: zero-terminated string at ($02) to $2007
a.L('PRINT'); a('LDY','imm',0)
a.L('prloop'); a('LDA','indy',0x02); a('BEQ','rel','prdone'); a('STA','abs',0x2007); a('INY'); a('BNE','rel','prloop')
a.L('prdone'); a('RTS')

# --- PRDEC: A (0-255) as 3 digits
a.L('PRDEC')
a('LDX','imm',0x30)
a.L('h100'); a('CMP','imm',100); a('BCC','rel','h100d'); a('SEC'); a('SBC','imm',100); a('INX'); a('JMP','abs','h100')
a.L('h100d'); a('STX','zp',TMP); a('PHA'); a('LDA','zp',TMP); a('STA','abs',0x2007); a('PLA')
a('LDX','imm',0x30)
a.L('h10'); a('CMP','imm',10); a('BCC','rel','h10d'); a('SEC'); a('SBC','imm',10); a('INX'); a('JMP','abs','h10')
a.L('h10d'); a('STX','zp',TMP); a('PHA'); a('LDA','zp',TMP); a('STA','abs',0x2007); a('PLA')
a('CLC'); a('ADC','imm',0x30); a('STA','abs',0x2007); a('RTS')

# --- DRAW: whole screen (rendering off while writing)
a.L('DRAW')
a('JSR','abs','WAITVB'); a('LDA','imm',0); a('STA','abs',0x2001)
a('LDA','zp',NODISK); a('STA','zp',EMPTY_SEEN); a('LDA','abs',HDR+0x15); a('STA','zp',SIDE_SEEN); a('LDA','abs',HDR+0x16); a('STA','zp',DISK_SEEN)
at(0, 0)
a('LDA','imm',0x20); a('LDX','imm',0); a('LDY','imm',4)     # 1024 bytes: 960 spaces + attributes
a.L('clr'); a('STA','abs',0x2007); a('DEX'); a('BNE','rel','clr'); a('DEY'); a('BNE','rel','clr')
a('LDA','imm',0x23); a('STA','abs',0x2006); a('LDA','imm',0xC0); a('STA','abs',0x2006)
a('LDA','imm',0); a('LDX','imm',64)
a.L('attr'); a('STA','abs',0x2007); a('DEX'); a('BNE','rel','attr')
text(5, 7, 'S_TITLE')
a('LDA','zp',NODISK); a('BEQ','rel','hasdisk')
text(9, 5, 'S_NODISK'); a('JMP','abs','drawkeys')
a.L('hasdisk')
text(9, 7, 'S_DISK')
a('LDA','abs',HDR+0x16); a('CLC'); a('ADC','imm',0x31); a('STA','abs',0x2007)
ldptr('S_SIDE'); a('JSR','abs','PRINT')
a('LDA','abs',HDR+0x15); a('CLC'); a('ADC','imm',0x41); a('STA','abs',0x2007)
text(11, 7, 'S_GAME')
a('LDA','abs',HDR+0x10); a('STA','abs',0x2007); a('LDA','abs',HDR+0x11); a('STA','abs',0x2007); a('LDA','abs',HDR+0x12); a('STA','abs',0x2007)
text(13, 7, 'S_SAVES'); a('LDA','abs',HDR+0x34); a('JSR','abs','PRDEC')
a.L('drawkeys')
text(17, 3, 'S_KA'); text(19, 3, 'S_KB'); text(21, 3, 'S_KS')
a('LDA','zp',STATUS); a('CMP','imm',1); a('BNE','rel','st2'); text(24, 3, 'S_SAVED'); a('JMP','abs','stdone')
a.L('st2'); a('CMP','imm',2); a('BNE','rel','st3'); text(24, 3, 'S_ASKED'); a('LDA','zp',ASKED); a('CLC'); a('ADC','imm',0x41); a('STA','abs',0x2007); a('JMP','abs','stdone')
a.L('st3'); a('CMP','imm',3); a('BNE','rel','st5'); text(24, 3, 'S_LOADED'); a('JMP','abs','stdone')
a.L('st5'); a('CMP','imm',5); a('BNE','rel','stdone'); text(24, 3, 'S_LOADING')
a.L('stdone')
text(26, 3, 'S_FOOT')
a('LDA','imm',0); a('STA','abs',0x2006); a('STA','abs',0x2006); a('STA','abs',0x2005); a('STA','abs',0x2005)
a('JSR','abs','WAITVB')
a('LDA','imm',0x0A); a('STA','abs',0x2001); a('RTS')

a.L('NMI'); a('RTI')

def s(lab, txt): a.L(lab); a.db(txt.encode('ascii') + b'\0')
s('S_TITLE', 'DEN FDS TEST DISK')
s('S_NODISK', 'NO DISK IN THE DRIVE')
s('S_DISK', 'DISK ')
s('S_SIDE', '   SIDE ')
s('S_GAME', 'DISK ID: ')
s('S_SAVES', 'SAVES ON DISK: ')
s('S_KA', 'A       SAVE TO DISK +1')
s('S_KB', 'B       ASK FOR OTHER SIDE')
s('S_KS', 'SELECT  LONG LOAD (4 SEC)')
s('S_SAVED', 'SAVED TO THE DISK')
s('S_ASKED', 'ASKED THE BIOS FOR SIDE ')
s('S_LOADED', 'LOAD DONE')
s('S_LOADING', 'LOADING...')
s('S_FOOT', 'HOMEBREW TEST - CC0')

code = a.assemble()
bios = bytearray([0xFF]) * 8192
font = font_bytes()
bios[0:len(font)] = font                       # font at $E000
a_font = 0xE000
bios[0x0445] = 0x60                            # $E445: RTS ("check disk header" entry point)
start = 0xE500 - 0xE000
assert start + len(code) < 0x1FFA, 'code too big'
bios[start:start+len(code)] = code
# fix FONT label (font is at $E000)
# (the assembler resolved 'FONT' to 0 because it is not inside the code block: patch the immediates)
lab = a.labels
def vec(addr, target): bios[addr-0xE000:addr-0xE000+2] = struct.pack('<H', target)
vec(0xFFFA, lab['NMI']); vec(0xFFFC, lab['RESET']); vec(0xFFFE, lab['NMI'])
# patch the two "LDA #<FONT / #>FONT" immediates: search the pattern A9 00 85 04 A9 00 85 05
pat = bytes([0xA9,0x00,0x85,0x04,0xA9,0x00,0x85,0x05])
i = bios.find(pat)
assert i > 0
bios[i+1] = a_font & 0xFF; bios[i+5] = a_font >> 8

# ------------------------------------------------------------------ disk images
def side(name, side_no, disk_no):
    d = bytearray(65500)
    h = bytearray(56)
    h[0] = 0x01; h[1:15] = b'*NINTENDO-HVC*'
    h[0x0F] = 0x00                              # manufacturer: none (homebrew)
    h[0x10:0x13] = name.encode('ascii')         # 3-letter disk ID shown on screen
    h[0x13] = 0x20; h[0x14] = 0x00
    h[0x15] = side_no; h[0x16] = disk_no; h[0x17] = 0; h[0x18] = 0; h[0x19] = 0
    h[0x1A:0x1F] = b'\xFF' * 5
    h[0x34] = 0                                 # "rewrite count": our save counter
    h[0x35] = side_no
    d[0:56] = h
    d[56] = 0x02; d[57] = 0                     # block 2: no files
    return bytes(d)

def fds(sides):
    return b'FDS\x1a' + bytes([len(sides)]) + b'\0' * 11 + b''.join(sides)

os.makedirs(OUT, exist_ok=True)
open(os.path.join(OUT, 'den-test-bios.rom'), 'wb').write(bios)
two_sides = fds([side('DEN', 0, 0), side('DEN', 1, 0)])
open(os.path.join(OUT, 'Den FDS Test (2 sides).fds'), 'wb').write(two_sides)
with zipfile.ZipFile(os.path.join(OUT, 'Den FDS Test (2 sides).zip'), 'w', zipfile.ZIP_DEFLATED) as z:
    z.writestr('Den FDS Test (zipped).fds', two_sides)
open(os.path.join(OUT, 'Den FDS Test (2 disks).fds'), 'wb').write(
    fds([side('DN2', 0, 0), side('DN2', 1, 0), side('DN2', 0, 1), side('DN2', 1, 1)]))
print('code bytes:', len(code), 'labels:', {k: hex(v) for k, v in lab.items() if k.isupper()})
