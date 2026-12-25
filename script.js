let currentNidNumber = "";

// ইমেজ প্রিভিউ লজিক
function validateImage(id) {
    const input = document.getElementById(`Img_${id}`);
    const preview = document.getElementById(`ImgPreview_${id}`);
    const file = input.files[0];
    if (file) {
        const validImageTypes = ['image/jpeg', 'image/png', 'image/gif', 'image/webp'];
        if (validImageTypes.includes(file.type)) {
            const reader = new FileReader();
            reader.onload = e => {
                preview.src = e.target.result;
            };
            reader.readAsDataURL(file);
        } else {
            input.value = '';
            preview.src = id === 1 ? 'useric.jpg' : 'Signic.png';
            alert('দয়া করে JPEG/PNG/GIF/WEBP ফাইল দিন');
        }
    }
}

// জন্ম তারিখ ফরম্যাটার (dd mmm yyyy)
function formatDOB(date) {
    const months = ["Jan","Feb","Mar","Apr","May","Jun","Jul","Aug","Sep","Oct","Nov","Dec"];
    let d = date.getDate().toString().padStart(2,'0');
    let m = months[date.getMonth()];
    let y = date.getFullYear();
    return `${d} ${m} ${y}`;
}

// প্রদানের তারিখ ফরম্যাটার (dd/mm/yyyy)
function formatDOI(date) {
    let d = date.getDate().toString().padStart(2,'0');
    let m = (date.getMonth() + 1).toString().padStart(2,'0');
    let y = date.getFullYear();
    return `${d}/${m}/${y}`;
}

// প্রদানের তারিখ আজকের দিন অটোফিল
window.addEventListener('DOMContentLoaded', () => {
    document.getElementById('DateofIssueInput').value = formatDOI(new Date());
    setupViewportPinning();
});

// কিবোর্ড ওপেন হলে বা জুম/স্ক্রল করলে বাটন যেন সবসময় কিবোর্ডের উপরে ও স্ক্রিনের নিচে পিন থাকে
function setupViewportPinning() {
    const formBtnBar = document.getElementById('form-btn-bar');
    const nidBtnBar = document.getElementById('nid-btn-bar');

    function updateButtonPosition() {
        if (!window.visualViewport) return;
        const vv = window.visualViewport;
        
        // কিবোর্ড ওপেন হলে নিচের যতটুকু জায়গা কিবোর্ডে ঢেকে গেছে তা বের করা
        const keyboardHeight = Math.max(0, window.innerHeight - (vv.height + vv.offsetTop));
        const bottomGap = keyboardHeight + 20; // কিবোর্ড বা স্ক্রিনের নিচ থেকে ২০px গ্যাপ

        formBtnBar.style.bottom = `${bottomGap}px`;
        nidBtnBar.style.bottom = `${bottomGap}px`;

        // জুম করলেও বাটনের সাইজ ও পজিশন ঠিক রাখা
        const scale = 1 / vv.scale;
        formBtnBar.style.transform = `scale(${scale})`;
        nidBtnBar.style.transform = `scale(${scale})`;
    }

    if (window.visualViewport) {
        window.visualViewport.addEventListener('resize', updateButtonPosition);
        window.visualViewport.addEventListener('scroll', updateButtonPosition);
    }
    window.addEventListener('scroll', updateButtonPosition);
}

// DOB ফিল্ডে date picker
document.getElementById('dobInput').addEventListener('focus', function(){
    this.type = 'date';
});
document.getElementById('dobInput').addEventListener('blur', function(){
    if(this.value){
        let dt = new Date(this.value);
        this.type = 'text';
        this.value = formatDOB(dt); 
    } else {
        this.type = 'text';
    }
});

// ইংরেজি সংখ্যা → বাংলা সংখ্যা
function engToBanglaDigits(str) {
    const map = {0:"০",1:"১",2:"২",3:"৩",4:"৪",5:"৫",6:"৬",7:"৭",8:"৮",9:"৯"};
    return str.replace(/[0-9]/g, d => map[d]);
}

// ফর্ম সাবমিট হ্যান্ডলার
document.getElementById('nidForm').addEventListener('submit', e => {
    e.preventDefault();

    const data = {
        photo: document.getElementById("ImgPreview_1").src,
        sign: document.getElementById("ImgPreview_2").src,
        nameBN: document.getElementById("nameBangla").value,
        nameEN: document.getElementById("nameEnglish").value,
        nid: document.getElementById("nidNo").value,
        fatherOrhusbandDrop: document.getElementById("parentOrHusband").value,
        fatherOrhusbandName: document.getElementById("parentHusbandName").value,
        motherName: document.getElementById("mName").value,
        dob: document.getElementById("dobInput").value,
        dop: document.getElementById("birthPlaceInput").value,
        blG: document.getElementById("bloodGroupInput").value,
        doi: engToBanglaDigits(document.getElementById("DateofIssueInput").value),
        FullAddress: document.getElementById("fulladdressInput").value
    };

    currentNidNumber = data.nid;

    // বারকোড তৈরি করা (সরাসরি Base64 PNG হিসেবে যাতে PDF ডাউনলোডে কখনো মিস না হয়)
    const barcodeRawText =
        `<pin>${data.nid}</pin>` +
        `<name>${data.nameEN.replace(/\s+/g, "+")}</name>` +
        `<DOB>${data.dob.replace(/\s+/g, "+")}</DOB>` +
        `<TYPE>A</TYPE><V>2.0</V>` +
        `<ds>302c021401f01e01d2bb703d206ab128ee007b4d45db462f02140c44258fe9c9457a657e05e572b3e613294bca87</ds>`;

    try {
        const canvas = document.createElement('canvas');
        bwipjs.toCanvas(canvas, {
            bcid: 'pdf417',
            text: barcodeRawText,
            scale: 3,
            columns: 4,
            paddingwidth: 0,
            paddingheight: 0
        });
        document.getElementById("barcodeimg").src = canvas.toDataURL("image/png");
    } catch (err) {
        const encoded =
            "%3Cpin%3E" + encodeURIComponent(data.nid) + "%3C%2Fpin%3E" +
            "%3Cname%3E" + data.nameEN.replace(/\s+/g, "+") + "%3C%2Fname%3E" +
            "%3CDOB%3E" + data.dob.replace(/\s+/g, "+") + "%3C%2FDOB%3E" +
            "%3CTYPE%3EA%3C%2FTYPE%3E%3CV%3E2.0%3C%2FV%3E" +
            "%3Cds%3E302c021401f01e01d2bb703d206ab128ee007b4d45db462f02140c44258fe9c9457a657e05e572b3e613294bca87%3C%2Fds%3E%0A";
        document.getElementById("barcodeimg").src = `https://barcode.tec-it.com/barcode.ashx?data=${encoded}&code=PDF417&imagetype=Png`;
    }

    // কার্ডে ডেটা বসানো
    document.getElementById("card-user-photo").src = data.photo || "useric.jpg";
    document.getElementById("card-user-sign").src = data.sign || "Signic.png";
    document.getElementById("card-nameBN").innerHTML = `<span style="font-weight: bold;">${data.nameBN}</span>`;
    document.getElementById("card-nameEN").innerText = data.nameEN;
    document.getElementById("card-IdNo").innerText = data.nid;
    document.getElementById("card-fatherOrhusbandDrop").innerText = data.fatherOrhusbandDrop + ":";
    document.getElementById("card-fatherOrhusbandName").innerText = data.fatherOrhusbandName;
    document.getElementById("card-motherName").innerText = data.motherName;
    document.getElementById("card-dob").innerText = data.dob;
    document.getElementById("card-dop").innerText = data.dop ? data.dop : ""; 
    document.getElementById("card-blG").innerText = data.blG ? data.blG : "";
    document.getElementById("card-doi").innerText = data.doi;
    document.getElementById("card-FullAddress").innerText = data.FullAddress;

    // ফর্ম ও ফর্মের বাটন হাইড করে NID কার্ড ও তার বাটন দেখানো
    document.getElementById("form-wrapper").style.display = "none";
    document.getElementById("form-btn-bar").style.display = "none";
    document.getElementById("nid-wrapper").style.display = "block";
    document.getElementById("nid-btn-bar").style.display = "flex";
    window.scrollTo(0, 0);
});

// ৭ ইঞ্চি প্রস্থ ও অটো হাইটে সরাসরি ট্রান্সপারেন্ট PDF ডাউনলোড ফাংশন
async function savePDF() {
    const btn = document.getElementById("savePdfBtn");
    const pageElement = document.getElementById("nid-page");
    const fileName = `nid-${currentNidNumber} by TDC.pdf`;

    btn.innerText = "Downloading...";
    btn.disabled = true;

    // মোবাইলে থাকলেও PDF তৈরির মুহূর্তে পাশাপাশি (Side-by-Side) মোডে নেওয়া
    pageElement.classList.add("pdf-export-mode");

    try {
        const canvas = await html2canvas(pageElement, {
            backgroundColor: null, // ১০০% ট্রান্সপারেন্ট ব্যাকগ্রাউন্ড
            scale: 4,              // হাই কোয়ালিটি রেজোলিউশন
            useCORS: true,
            logging: false
        });

        const imgData = canvas.toDataURL("image/png");
        
        // প্রস্থ ৭ ইঞ্চি ফিক্সড এবং হাইট কার্ডের অনুপাতে অটোমেটিক নির্ধারণ
        const pdfWidth = 7; 
        const pdfHeight = (canvas.height * pdfWidth) / canvas.width;

        const { jsPDF } = window.jspdf;
        const pdf = new jsPDF({
            orientation: pdfWidth > pdfHeight ? "landscape" : "portrait",
            unit: "in", // ইঞ্চি (inch) এককে পেজ সেটআপ
            format: [pdfWidth, pdfHeight],
            compress: true
        });

        pdf.addImage(imgData, "PNG", 0, 0, pdfWidth, pdfHeight, undefined, "FAST");

        // যদি Kodular অ্যাপের ভেতরে থাকে তবে Base64 ডেটা অ্যাপে পাঠাবে
        if (window.AppInventor && window.AppInventor.setWebViewString) {
            const base64PDF = pdf.output("datauristring").split(",")[1];
            window.AppInventor.setWebViewString(fileName + "||" + base64PDF);
        }

        // ব্রাউজারে সরাসরি ডাউনলোড
        pdf.save(fileName);
    } catch (error) {
        alert("PDF তৈরি করতে সমস্যা হয়েছে: " + error.message);
    } finally {
        // আবার মোবাইলের উপর-নিচ প্রিভিউতে ফিরিয়ে আনা
        pageElement.classList.remove("pdf-export-mode");
        btn.innerText = "Save PDF";
        btn.disabled = false;
    }
}

// পুনরায় ফর্মে ফিরে যাওয়ার বাটন ফাংশন
function goBack() {
    document.getElementById("nid-wrapper").style.display = "none";
    document.getElementById("nid-btn-bar").style.display = "none";
    document.getElementById("form-wrapper").style.display = "flex";
    document.getElementById("form-btn-bar").style.display = "flex";
}