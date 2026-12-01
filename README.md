# 🌊 Flood Victim Rescue and Relief Network

\<p align="center">
&#x20; \<strong>A Smart Java-Based Desktop Application for Flood Relief Coordination and Resource Management\</strong>
\</p>

\<p align="center">
&#x20; \<img src="[https://img.shields.io/badge/Language-Java-orange?style=for-the-badge&logo=openjdk](https://img.shields.io/badge/Language-Java-orange?style=for-the-badge\&logo=openjdk)" alt="Java"/>
&#x20; \<img src="[https://img.shields.io/badge/GUI-Java%20Swing-blue?style=for-the-badge](https://img.shields.io/badge/GUI-Java%20Swing-blue?style=for-the-badge)" alt="Java Swing"/>
&#x20; \<img src="[https://img.shields.io/badge/Concepts-OOP%20%7C%20DSA-purple?style=for-the-badge](https://img.shields.io/badge/Concepts-OOP%20%7C%20DSA-purple?style=for-the-badge)" alt="OOP and DSA"/>
&#x20; \<img src="[https://img.shields.io/badge/Project-Academic-success?style=for-the-badge](https://img.shields.io/badge/Project-Academic-success?style=for-the-badge)" alt="Academic Project"/>
\</p>

---

## 📌 Overview

**Flood Victim Rescue and Relief Network** is a Java-based desktop application developed to support flood relief coordination, affected-area management, intelligent resource allocation, and volunteer management.

The system demonstrates how **Object-Oriented Programming (OOP), Data Structures, and Algorithms (DSA)** can be applied to a practical disaster-management scenario.

It provides separate interfaces for administrators and families, supports priority-based relief distribution, manages available resources, and assists volunteer coordination through graph-based route planning.

The application also integrates external weather and flood data services to support its demonstration and decision-support features.

> ⚠️ **Disclaimer:** This is an academic software prototype. Priority scores, assessment inputs, and demonstration scenarios are model-based. The application is not an official disaster-management platform and must not be treated as a source of verified emergency information.

## ✨ Key Features

### 🖥️ User Interface and Authentication

- Animated welcome screen.
- Separate Admin and Family login interfaces.
- Family account registration and authentication.
- Role-based access interfaces.

### 📊 Admin Dashboard

- Centralized administrative dashboard.
- Overview of affected areas and relief resources.
- Access to major relief-management modules.

### 🏘️ Affected Area Management

- Add and manage flood-affected areas.
- Track affected population and severity.
- Monitor food, water, and medicine shortages.
- Consider vulnerable population during priority assessment.
- Assign priority levels to affected areas.

### 📦 Resource Management

- Manage available relief inventory.
- Monitor resource availability.
- Allocate resources according to area priority.
- Support Greedy and Balanced-Greedy allocation strategies.

### 🚑 Volunteer Management and Route Planning

- Register and manage volunteers.
- Maintain volunteer skill information:
  - Medical
  - Rescue
  - Logistics
  - Cooking
- Model road networks using graph representation.
- Calculate shortest routes using Dijkstra's algorithm.

### 👨‍👩‍👧 Family Relief Services

- Family login and registration.
- View allocated relief package information.
- Confirm receipt of distributed relief packages.
- Maintain receipt confirmation records.

### ✍️ Receipt Confirmation

- Electronic signature-based receipt confirmation.
- Track Pending and Received statuses.
- Maintain confirmation records for relief distribution.

### 🌦️ External Data Integration

- Open-Meteo Weather API integration.
- Open-Meteo Flood API integration using GloFAS-based flood information.
- Java HttpClient for API communication.
- Demo and fallback scenario support when external data is unavailable.

### 🧪 Simulation and Reporting

- Predefined demo scenarios for application testing.
- What-if simulation for evaluating alternative resource allocation scenarios.
- Daily, weekly, and monthly PDF report generation.

---

## 📸 Application Screenshots

The following screenshots demonstrate the main application interfaces and workflows.

### 1. 🏠 Welcome Screen



### 2. 🔐 Admin Login



### 3. 👨‍👩‍👧 Family Login



### 4. 📊 Admin Dashboard



### 5. 🏘️ Affected Area Management



### 6. 📦 Resource Management



### 7. ✍️ Receipt Confirmation



### 8. 🧪 Demo Scenario



---

## 🧠 Data Structures and Algorithms

The project applies several fundamental DSA concepts to support relief coordination and resource allocation.

| Concept                        | Application                                    |
| ------------------------------ | ---------------------------------------------- |
| Custom Array-Based Binary Heap | Efficient affected-area prioritization         |
| Priority Queue                 | Managing areas according to priority scores    |
| Greedy Algorithm               | Resource allocation                            |
| Balanced-Greedy Strategy       | Alternative resource distribution              |
| Graph                          | Representing road networks                     |
| Dijkstra's Algorithm           | Shortest-path calculation for volunteer routes |

### 🎯 Priority-Based Assessment

The system calculates an area priority score using project-defined weighted factors, including:

- Affected population
- Flood severity
- Food shortage
- Water shortage
- Medicine shortage
- Vulnerable population

The resulting score supports the classification of affected areas into priority levels and helps demonstrate resource allocation decisions.

**Note:** The scoring formula is a project-specific decision-support model, not a scientifically validated or officially adopted disaster assessment index.

---

## 🛠️ Technology Stack

| Category             | Technology                                 |
| -------------------- | ------------------------------------------ |
| Programming Language | Java                                       |
| GUI Framework        | Java Swing                                 |
| Programming Paradigm | Object-Oriented Programming                |
| Data Structures      | Arrays, Binary Heap, Priority Queue, Graph |
| Algorithms           | Greedy, Balanced-Greedy, Dijkstra          |
| API Communication    | Java HttpClient                            |
| Weather Data         | Open-Meteo Weather API                     |
| Flood Data           | Open-Meteo Flood API                       |
| Concurrency          | ExecutorService, SwingWorker               |
| Data Persistence     | Local File-Based Storage                   |
| Password Security    | SHA-256 Hashing                            |
| Reporting            | PDF Generation                             |

---

## ⚙️ Application Workflow

1. The user opens the application through the welcome screen.
2. The user selects the appropriate Admin or Family interface.
3. Administrators manage affected areas and available resources.
4. The system calculates priority scores using predefined assessment factors.
5. Areas are prioritized for relief allocation.
6. Available resources are allocated using the implemented allocation strategies.
7. Volunteers can be managed according to their skills and route requirements.
8. Families can view their relief package information and confirm receipt.
9. Administrators can review operational information and generate reports.

---

## 📁 Project Structure

```text
Flood-Victim-Rescue-Relief-Network/
│
├── README.md
│
├── .gitignore
│
├── src/
│   └── FloodVictimRescueAndReliefNetwork.java
│
└── Screenshots/
    ├── 01-welcome-screen.jpeg
    ├── 02-admin-login.jpeg
    ├── 03-family-login.jpeg
    ├── 04-admin-dashboard.jpeg
    ├── 05-affected-area-management.jpeg
    ├── 06-resource-management.jpeg
    ├── 07-receipt-confirmation.jpeg
    └── 08-demo-scenario.jpeg
```

---

## 🚀 Getting Started

### Prerequisites

- Java Development Kit (JDK) 11 or later.
- A Java-compatible IDE such as IntelliJ IDEA, Eclipse, or VS Code.
- Internet connection for retrieving external API information.

### Run the Application

1. Clone the repository:

   ```bash
   git clone https://github.com/mjnadira2005-source/Flood-Victim-Rescue-Relief-Network.git
   ```

2. Open the project in your preferred Java IDE.

3. Navigate to:

   ```text
   src/FloodVictimRescueAndReliefNetwork.java
   ```

4. Configure any required external libraries and application settings.

5. Run the Java source file containing the application's `main()` method.

> **Note:** Runtime configuration and any external library requirements depend on the project setup. API-dependent features require an internet connection; demo scenarios can be used for demonstration when live data is unavailable.

---

## 🔐 Data Management and Security

- Uses local file-based persistence for application records.
- Maintains family, activity, and receipt confirmation information.
- Applies SHA-256 hashing for family password storage.
- Uses separate administrator and family access interfaces.

The application is designed as a local desktop prototype rather than a centralized cloud-based multi-user system.

---

## ⚠️ Limitations

- Uses local file storage instead of a centralized database.
- Administrator credentials are configured within the application source.
- Priority assessment depends on predefined model-based inputs.
- External API availability may affect live data retrieval.
- Does not provide real-time GPS tracking or live traffic information.
- Designed for academic demonstration rather than direct operational deployment during emergencies.

---

## 🔮 Future Scope

Potential improvements include:

- Integration with a centralized database.
- More secure authentication and role-based authorization.
- Real-time GPS-based volunteer tracking.
- Live road and traffic data integration.
- Improved disaster assessment using verified data sources.
- Cloud-based deployment and multi-user accessibility.
- Advanced analytics and predictive resource planning.

---

## 🎓 Academic Information

**Course:** ICT-2200 – Project Work-II and Course Viva

**Institution:** Institute of Information Technology (IIT), Jahangirnagar University, Bangladesh

**Project Supervisor:**

**Prof. Dr. Jesmin Akhter**
Professor
Institute of Information Technology
Jahangirnagar University

---

## 👩‍💻 Development Team

Developed by:

1. **Mst. Khadiza Tul Kubra Mimi**
2. **Mehzatul Jannat Nadira**
3. **Masbuba Tabassum Mim**

---

\<p align="center">   \<strong>🌊 Flood Victim Rescue and Relief Network\</strong>   \<br/>   \<em>Applying Data Structures and Algorithms to a Real-World Disaster Management Scenario.\</em>   \<br/>\<br/>   Developed as an academic project at the Institute of Information Technology, Jahangirnagar University. \</p>
