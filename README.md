# 🌊 Flood Victim Rescue and Relief Network

**A Smart Java-Based Desktop Application for Flood Relief Coordination and Resource Management**

![Java](https://img.shields.io/badge/Language-Java-orange?style=for-the-badge&logo=openjdk)
![Java Swing](https://img.shields.io/badge/GUI-Java%20Swing-blue?style=for-the-badge)
![OOP and DSA](https://img.shields.io/badge/Concepts-OOP%20%7C%20DSA-purple?style=for-the-badge)
![Academic Project](https://img.shields.io/badge/Project-Academic-success?style=for-the-badge)

---

## 📌 Overview

**Flood Victim Rescue and Relief Network** is a Java-based desktop application developed to support flood relief coordination, affected-area management, intelligent resource allocation, and volunteer management.

The system demonstrates how **Object-Oriented Programming (OOP), Data Structures, and Algorithms (DSA)** can be applied to a practical disaster-management scenario.

It provides separate interfaces for administrators and families, supports priority-based relief distribution, manages available resources, and assists volunteer coordination through graph-based route planning.

The application also integrates external weather and flood data services to support its demonstration and decision-support features.

> ⚠️ **Disclaimer:** This is an academic software prototype. Priority scores, assessment inputs, and demonstration scenarios are model-based. The application is not an official disaster-management platform and must not be treated as a source of verified emergency information.

---

## 🆕 Latest Update — Volunteer Route Map & Bug Fixes

The Volunteer Route Map has been enhanced to support route planning, road distance calculation, and volunteer coordination. This update also includes bug fixes and improvements to route management.

### Route Map Features

- Display routes from a volunteer's base location to the assigned area, including the volunteer's name, skill, starting point, and destination.
- Calculate road distance and estimated travel time using OSRM and OpenStreetMap.
- Switch between Curved Line and Real Road Path visualization modes.
- Zoom, pan, and reset the map; display district and hub labels using OpenStreetMap tiles.
- View color-coded routes, animated markers, a route legend, and selected route details.
- Use estimated distances when offline and update them when internet connectivity returns.
- Cache geocoded locations and calculated routes in `data/routes_cache.txt`.
- Refresh cached distances, clear manually added routes, and open a selected route in Google Maps.
- Automatically refresh routes after volunteer assignment and synchronize distances with the Volunteers page.

### Bug Fixes and Improvements

- Improved route calculation and refresh behavior.
- Improved distance synchronization between the Route Map and Volunteers page.

---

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
- Display volunteer routes on an interactive map.
- Calculate road distances and estimated travel times using OSRM and OpenStreetMap.
- Support offline distance estimates, route caching, and Google Maps navigation.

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

![Welcome Screen](Screenshots/Welcome%20Screen.jpg)

### 2. 🔐 Admin Login

![Admin Login](Screenshots/Admin%20Login.jpg)

### 3. 👨‍👩‍👧 Family Login

![Family Login](Screenshots/Family%20Login.jpg)

### 4. 📊 Admin Dashboard

![Admin Dashboard](Screenshots/Admin%20Dashboard.jpg)

### 5. 🏘️ Affected Area Management

![Affected Area Management](Screenshots/Affected%20Area%20Management.jpg)

### 6. 📦 Resource Management

![Resource Management](Screenshots/Resource%20Management.jpg)

### 7. ✍️ Receipt Confirmation

![Receipt Confirmation](Screenshots/Receipt%20Confirmation.jpg)

### 8. 🚑 Volunteer Management

![Volunteer Management](Screenshots/Volunteer.jpg)

### 9. 🗺️ Route Map

![Route Map](Screenshots/Route%20Map.jpg)

### 10. 🧪 Demo Scenario

![Demo Scenario](Screenshots/Demo%20Scenerio.jpg)

---

## 🧠 Data Structures and Algorithms

The project applies several fundamental DSA concepts to support relief coordination and resource allocation.

| Concept | Application |
|---|---|
| Custom Array-Based Binary Heap | Efficient affected-area prioritization |
| Priority Queue | Managing areas according to priority scores |
| Greedy Algorithm | Resource allocation |
| Balanced-Greedy Strategy | Alternative resource distribution |
| Graph | Representing road networks |
| Dijkstra's Algorithm | Shortest-path calculation for volunteer routes |

### 🎯 Priority-Based Assessment

The system calculates an area priority score using project-defined weighted factors, including:

- Affected population
- Flood severity
- Food shortage
- Water shortage
- Medicine shortage
- Vulnerable population

The resulting score supports the classification of affected areas into priority levels and helps demonstrate resource allocation decisions.

> **Note:** The scoring formula is a project-specific decision-support model, not a scientifically validated or officially adopted disaster assessment index.

---

## 🛠️ Technology Stack

| Category | Technology |
|---|---|
| Programming Language | Java |
| GUI Framework | Java Swing |
| Programming Paradigm | Object-Oriented Programming |
| Data Structures | Arrays, Binary Heap, Priority Queue, Graph |
| Algorithms | Greedy, Balanced-Greedy, Dijkstra |
| API Communication | Java HttpClient |
| Weather Data | Open-Meteo Weather API |
| Flood Data | Open-Meteo Flood API |
| Concurrency | ExecutorService, SwingWorker |
| Data Persistence | Local File-Based Storage |
| Password Security | SHA-256 Hashing |
| Reporting | PDF Generation |
| Road Routing | OSRM |
| Interactive Mapping | OpenStreetMap |
| Navigation | Google Maps |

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
├── .gitignore
│
├── src/
│   └── FloodVictimRescueAndReliefNetwork.java
│
├── data/
│   └── routes_cache.txt (generated at runtime)
│
└── Screenshots/
    ├── .gitkeep
    ├── Welcome Screen.jpg
    ├── Admin Login.jpg
    ├── Family Login.jpg
    ├── Admin Dashboard.jpg
    ├── Affected Area Management.jpg
    ├── Resource Management.jpg
    ├── Receipt Confirmation.jpg
    ├── Volunteer.jpg
    ├── Route Map.jpg
    └── Demo Scenerio.jpg
```

---

## 🚀 Getting Started

### Prerequisites

- Java Development Kit (JDK) 11 or later.
- A Java-compatible IDE such as IntelliJ IDEA, Eclipse, or VS Code.
- Internet connection for retrieving external API information.

### Run the Application

**1. Clone the repository:**

```bash
git clone https://github.com/mjnadira2005-source/Flood-Victim-Rescue-Relief-Network.git
```

**2. Open the project in your preferred Java IDE.**

**3. Navigate to the source file:**

```text
src/FloodVictimRescueAndReliefNetwork.java
```

**4. Configure any required external libraries and application settings.**

**5. Run the Java source file containing the application's `main()` method.**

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
- Road routing and map tiles require internet access; offline distances are estimates.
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

**🌊 Flood Victim Rescue and Relief Network**

*Applying Data Structures and Algorithms to a Real-World Disaster Management Scenario.*

Developed as an academic project at the Institute of Information Technology, Jahangirnagar University.
