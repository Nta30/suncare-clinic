"""Decode the actual SePay image; test tools are installed only under ignored backend/target."""
import sys
import os
import binascii
sys.path.insert(0, os.environ['SUNCARE_QR_DECODER'])
from PIL import Image
import zxingcpp

def tlv(value):
    result = {}
    while value:
        length = int(value[2:4])
        assert len(value) >= 4 + length
        result[value[:2]] = value[4:4 + length]
        value = value[4 + length:]
    return result

result = zxingcpp.read_barcode(Image.open(sys.argv[1]))
assert result is not None, 'QR image could not be decoded'
payload = result.text
root = tlv(payload)
account = tlv(tlv(root['38'])['01'])
assert account['00'] == '970422', 'Wrong MB BIN'
assert account['01'] == sys.argv[2], 'Wrong receiving account'
assert root['54'] == sys.argv[3], 'Wrong QR amount'
assert tlv(root['62'])['08'] == sys.argv[4], 'Wrong payment reference'
assert root['53'] == '704'
assert root['63'] == format(binascii.crc_hqx(payload[:-4].encode('ascii'), 0xffff), '04X')
print('PASS actual VietQR image: MB account, amount, reference, VND, CRC')
