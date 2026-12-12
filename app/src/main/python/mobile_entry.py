"""Offline inference adapter for the Kotonoha-KKC-24M-Q4 E1_opt-B/4T configuration."""
import unicodedata
from tied_entry import create_engine
class LiveEngine:
    def __init__(self,root,bridge):self.inner=create_engine('E1_opt-B',root,bridge,4)
    def convert(self,ctx,reading,detail=False,timing=False):
        context=unicodedata.normalize('NFC',ctx or '')[-40:]
        return self.inner.convert(context,reading or '',detail,False)
    def close(self):self.inner.close()
